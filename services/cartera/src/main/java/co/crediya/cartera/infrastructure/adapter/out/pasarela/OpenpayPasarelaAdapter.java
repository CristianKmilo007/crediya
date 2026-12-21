package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador de salida: implementa {@link PasarelaPagosPort} con la API REST de Openpay Colombia.
 *
 * <p>Solo existe cuando {@code crediya.pagos.pasarela=openpay}; con {@code simulada} ni siquiera se crea y las llaves
 * pueden faltar. Al crearse valida la configuración y, si falta algo, el servicio no arranca (mejor fallar al inicio
 * que descubrirlo con el primer pago de un cliente). Los mensajes de error nombran el problema pero nunca incluyen
 * los valores configurados.
 *
 * <p>Usa dos llamadas de la API, ambas autenticadas con la llave privada como usuario de HTTP Basic y contraseña
 * vacía:
 * <ul>
 *   <li>{@code POST /v1/{merchantId}/charges}: crea un cobro con tarjeta y redirección ({@code confirm=false}); la
 *       respuesta trae el identificador del cobro y la URL del formulario de pago.</li>
 *   <li>{@code GET /v1/{merchantId}/charges/{id}}: consulta el estado del cobro.</li>
 * </ul>
 *
 * <p>Cualquier error de la pasarela (HTTP 4xx o 5xx, red, tiempo agotado o respuesta incompleta) se traduce a
 * {@link PasarelaNoDisponibleException}. Del error de Openpay se registra, a nivel WARN, el código, la descripción y
 * el identificador de la petición; nunca se registran encabezados ni llaves.
 *
 * <p>No se usa el SDK oficial de Java: solo hacen falta dos llamadas y el SDK traería su propio cliente HTTP y su
 * propio JSON a un servicio que ya tiene {@link RestClient}; además, sus llamadas no se pueden simular en pruebas.
 */
@Component
@ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
class OpenpayPasarelaAdapter implements PasarelaPagosPort {

    private static final Logger LOG = LoggerFactory.getLogger(OpenpayPasarelaAdapter.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Nombre corto que se guarda en cada intento de pago. */
    static final String NOMBRE = "openpay";
    /** Longitud máxima de la descripción del cobro que acepta Openpay. */
    static final int MAX_DESCRIPCION = 250;
    /** Longitud máxima del nombre del cliente que acepta Openpay. */
    static final int MAX_NOMBRE = 100;
    /** Nombre que se envía cuando el token del cliente no trae el suyo. */
    static final String NOMBRE_GENERICO = "Cliente CrediYa";
    private static final String MOTIVO_RECHAZADO = "El cobro no se pudo completar";
    private static final String MOTIVO_REVERTIDO = "El cobro fue revertido por la pasarela";

    private final String merchantId;
    private final String dominioCorreoClientes;
    private final RestClient cliente;

    /** Constructor de producción: arma el cliente HTTP con los tiempos de conexión y de lectura configurados. */
    @Autowired
    OpenpayPasarelaAdapter(OpenpayProperties propiedades) {
        this(propiedades, RestClient.builder().requestFactory(fabricaConTiempos(propiedades)));
    }

    /**
     * Constructor con un {@link RestClient.Builder} ya preparado. Lo usan las pruebas para enlazar un servidor simulado
     * ({@code MockRestServiceServer}) y así no llamar nunca a Openpay de verdad.
     */
    OpenpayPasarelaAdapter(OpenpayProperties propiedades, RestClient.Builder constructor) {
        validar(propiedades);
        this.merchantId = propiedades.merchantId();
        this.dominioCorreoClientes = propiedades.dominioCorreoClientes();
        this.cliente = constructor
                .baseUrl(propiedades.urlBase())
                .defaultHeaders(cabeceras -> {
                    // Basic: la llave privada es el usuario y la contraseña va vacía.
                    cabeceras.setBasicAuth(propiedades.privateKey(), "");
                    cabeceras.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
                })
                .build();
    }

    @Override
    public String nombre() {
        return NOMBRE;
    }

    @Override
    public CobroCreado crearCobro(SolicitudCobro solicitud) {
        String cuerpoRespuesta = ejecutar("crear el cobro", () -> cliente.post()
                .uri("/v1/{merchantId}/charges", merchantId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpoDelCobro(solicitud))
                .retrieve()
                .body(String.class));
        JsonNode respuesta = leer(cuerpoRespuesta);
        String id = texto(respuesta.path("id"));
        String url = texto(respuesta.path("payment_method").path("url"));
        if (id == null || url == null) {
            LOG.warn("Openpay respondió al crear el cobro sin identificador o sin URL de pago");
            throw new PasarelaNoDisponibleException();
        }
        return new CobroCreado(id, url);
    }

    @Override
    public ResultadoCobro consultarCobro(String transaccionId) {
        String cuerpoRespuesta = ejecutar("consultar el cobro", () -> cliente.get()
                .uri("/v1/{merchantId}/charges/{id}", merchantId, transaccionId)
                .retrieve()
                .body(String.class));
        JsonNode respuesta = leer(cuerpoRespuesta);
        String estado = texto(respuesta.path("status"));
        if (estado == null) {
            LOG.warn("Openpay respondió al consultar el cobro sin estado; se trata como pendiente");
            return new ResultadoCobro(EstadoCobro.PENDIENTE, null);
        }
        return switch (estado) {
            case "completed" -> new ResultadoCobro(EstadoCobro.APROBADO, null);
            case "failed", "cancelled" -> {
                String motivo = texto(respuesta.path("error_message"));
                yield new ResultadoCobro(EstadoCobro.RECHAZADO, motivo != null ? motivo : MOTIVO_RECHAZADO);
            }
            case "refunded", "chargeback_accepted" -> new ResultadoCobro(EstadoCobro.RECHAZADO, MOTIVO_REVERTIDO);
            case "charge_pending", "in_progress", "chargeback_pending" ->
                    new ResultadoCobro(EstadoCobro.PENDIENTE, null);
            default -> {
                LOG.warn("Openpay devolvió un estado de cobro desconocido ({}); se trata como pendiente", estado);
                yield new ResultadoCobro(EstadoCobro.PENDIENTE, null);
            }
        };
    }

    // ---- Armado de la solicitud ----

    /**
     * Monto que se cobra en Openpay: el valor de la cuota redondeado hacia arriba al peso entero.
     *
     * <p>Openpay Colombia solo acepta pesos enteros (comprobado en el sandbox real: {@code 519348.94} fue rechazado
     * con HTTP 400 «Amount invalid»), mientras que CrediYa guarda las cuotas con dos decimales. Redondear hacia
     * arriba garantiza que el cobro nunca quede por debajo de la deuda, con a lo sumo 0,99 COP de más. CrediYa sigue
     * registrando el valor exacto de la cuota; este redondeo solo afecta lo que se envía a la pasarela.
     *
     * <p>Con escala cero, {@link BigDecimal} se serializa como entero JSON (519349), sin punto decimal ni notación
     * científica.
     */
    static BigDecimal montoEnPesosEnteros(BigDecimal valor) {
        return valor.setScale(0, RoundingMode.CEILING);
    }

    /**
     * Cuerpo JSON del cobro. {@code amount} sale en pesos enteros, redondeado hacia arriba (véase
     * {@link #montoEnPesosEnteros(BigDecimal)}).
     */
    private Map<String, Object> cuerpoDelCobro(SolicitudCobro solicitud) {
        Map<String, Object> datosCliente = new LinkedHashMap<>();
        datosCliente.put("name", nombreDelCliente(solicitud.pagador().nombre()));
        datosCliente.put("email", correoDelCliente(solicitud.pagador().clienteId().valor()));

        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("method", "card");
        cuerpo.put("amount", montoEnPesosEnteros(solicitud.valor().valor()));
        cuerpo.put("currency", "COP");
        cuerpo.put("iva", "0");
        cuerpo.put("description", recortar(solicitud.descripcion(), MAX_DESCRIPCION));
        cuerpo.put("order_id", solicitud.referencia().toString());
        cuerpo.put("customer", datosCliente);
        cuerpo.put("confirm", false);
        cuerpo.put("send_email", false);
        cuerpo.put("redirect_url", solicitud.urlRetorno());
        return cuerpo;
    }

    private static String nombreDelCliente(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return NOMBRE_GENERICO;
        }
        return recortar(nombre.strip(), MAX_NOMBRE);
    }

    /**
     * Correo sintético {@code <cliente>@<dominio>}: el token no trae correo y Openpay lo exige. Los caracteres que
     * no son válidos en la parte local se cambian por guiones. Con {@code send_email=false} nunca se envía nada a
     * esa dirección.
     */
    private String correoDelCliente(String clienteId) {
        String local = clienteId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._+-]", "-");
        return local + "@" + dominioCorreoClientes;
    }

    private static String recortar(String texto, int maximo) {
        if (texto == null) {
            return "";
        }
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }

    // ---- Ejecución y manejo de errores ----

    /** Una llamada HTTP a Openpay que devuelve el cuerpo de la respuesta como texto. */
    @FunctionalInterface
    private interface Llamada {
        String ejecutar();
    }

    /**
     * Ejecuta la llamada y traduce cualquier fallo a {@link PasarelaNoDisponibleException}. Un error HTTP se registra
     * con los campos del objeto de error de Openpay (sin encabezados ni llaves); un fallo de red o de tiempo se
     * registra con el tipo de excepción y se conserva como causa.
     */
    private String ejecutar(String accion, Llamada llamada) {
        try {
            return llamada.ejecutar();
        } catch (RestClientResponseException e) {
            registrarErrorHttp(accion, e);
            throw new PasarelaNoDisponibleException();
        } catch (RestClientException e) {
            LOG.warn("No se pudo {} en Openpay: {}", accion, e.getClass().getSimpleName());
            throw new PasarelaNoDisponibleException(e);
        }
    }

    /** Registra el error devuelto por Openpay: estado HTTP, código, descripción e identificador de la petición. */
    private static void registrarErrorHttp(String accion, RestClientResponseException e) {
        String codigo = null;
        String descripcion = null;
        String peticion = null;
        try {
            JsonNode error = JSON.readTree(e.getResponseBodyAsString());
            codigo = texto(error.path("error_code"));
            descripcion = texto(error.path("description"));
            peticion = texto(error.path("request_id"));
        } catch (RuntimeException ignorada) {
            // El cuerpo no es el objeto de error de Openpay (por ejemplo, una página HTML de un proxy): solo se
            // registra el estado HTTP.
        }
        LOG.warn("Openpay respondió HTTP {} al {}: error_code={}, description={}, request_id={}",
                e.getStatusCode().value(), accion, codigo, descripcion, peticion);
    }

    private static JsonNode leer(String cuerpo) {
        if (cuerpo == null || cuerpo.isBlank()) {
            LOG.warn("Openpay respondió con un cuerpo vacío");
            throw new PasarelaNoDisponibleException();
        }
        try {
            return JSON.readTree(cuerpo);
        } catch (RuntimeException e) {
            LOG.warn("Openpay respondió con un cuerpo que no es JSON");
            throw new PasarelaNoDisponibleException();
        }
    }

    /** El texto del nodo, o {@code null} si falta, es nulo, no es texto o está en blanco. */
    private static String texto(JsonNode nodo) {
        if (nodo == null || !nodo.isString()) {
            return null;
        }
        String valor = nodo.asString();
        return valor.isBlank() ? null : valor;
    }

    // ---- Configuración ----

    /** Fabrica de peticiones del JDK con los tiempos de conexión y de lectura configurados. */
    private static JdkClientHttpRequestFactory fabricaConTiempos(OpenpayProperties propiedades) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(propiedades.tiempoConexion()).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(propiedades.tiempoLectura());
        return fabrica;
    }

    /**
     * Falla al arrancar si la configuración de Openpay es inutilizable. Los mensajes nombran la variable de entorno
     * que hay que revisar y nunca incluyen los valores.
     */
    private static void validar(OpenpayProperties propiedades) {
        if (propiedades.merchantId() == null || propiedades.merchantId().isBlank()) {
            throw new IllegalStateException(
                    "PAGOS_PASARELA=openpay requiere OPENPAY_MERCHANT_ID (el identificador del comercio en Openpay)");
        }
        if (propiedades.privateKey() == null || propiedades.privateKey().isBlank()) {
            throw new IllegalStateException(
                    "PAGOS_PASARELA=openpay requiere OPENPAY_PRIVATE_KEY (la llave privada que empieza por sk_)");
        }
        if (!propiedades.privateKey().startsWith("sk_")) {
            throw new IllegalStateException("OPENPAY_PRIVATE_KEY debe ser la llave privada, que empieza por sk_. "
                    + "Es probable que se haya copiado la llave pública (pk_) por error");
        }
        if (propiedades.urlBase() == null || !propiedades.urlBase().startsWith("https://")) {
            throw new IllegalStateException(
                    "OPENPAY_URL_BASE debe empezar por https:// porque la llave privada viaja en cada petición");
        }
    }
}
