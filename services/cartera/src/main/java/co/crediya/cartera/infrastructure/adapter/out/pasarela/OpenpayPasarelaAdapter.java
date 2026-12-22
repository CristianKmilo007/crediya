package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.domain.IntentoPagoId;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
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
import org.springframework.web.client.HttpClientErrorException;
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
 * <p>Usa estas llamadas de la API, todas autenticadas con la llave privada como usuario de HTTP Basic y contraseña
 * vacía:
 * <ul>
 *   <li>{@code POST /v1/{merchantId}/checkouts}: crea la página de pago de Openpay (Webcheckout), donde el cliente
 *       elige tarjeta, PSE o efectivo en un punto de pago; la respuesta trae el identificador de la página y su
 *       enlace ({@code checkout_link}). Openpay no crea ningún cobro hasta que el cliente paga.</li>
 *   <li>{@code GET /v1/{merchantId}/charges?order_id=...}: lista los cobros de un intento (el {@code order_id} es el
 *       identificador del intento) y el adaptador los resume en un solo resultado. El pago se sigue por los cobros que
 *       genera la página, no por la página. Sirve también para los intentos antiguos, que se crearon con un cobro de
 *       tarjeta cuyo {@code order_id} es el mismo.</li>
 *   <li>{@code PUT /v1/{merchantId}/checkouts/{checkoutId}?status=expired}: cierra la página de pago; cuando Openpay
 *       responde 400, {@code GET /v1/{merchantId}/checkouts/{checkoutId}} dice en qué estado quedó (véase
 *       {@link #cerrarPagina(String)}).</li>
 * </ul>
 *
 * <p>Cualquier error de la pasarela (HTTP 4xx o 5xx, red, tiempo agotado o respuesta incompleta) se traduce a
 * {@link PasarelaNoDisponibleException}, salvo los 400 y 404 del cierre de la página, que son respuestas esperadas.
 * Del error de Openpay se registra, a nivel WARN, el código, la descripción y el identificador de la petición; nunca se
 * registran encabezados ni llaves.
 *
 * <p>No se usa el SDK oficial de Java: solo hacen falta unas pocas llamadas y el SDK traería su propio cliente HTTP y su
 * propio JSON a un servicio que ya tiene {@link RestClient}; además, sus llamadas no se pueden simular en pruebas.
 */
@Component
@ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
class OpenpayPasarelaAdapter implements PasarelaPagosPort {

    private static final Logger LOG = LoggerFactory.getLogger(OpenpayPasarelaAdapter.class);
    static final JsonMapper JSON = JsonMapper.builder().build();

    /** Nombre corto que se guarda en cada intento de pago. */
    static final String NOMBRE = "openpay";
    /** Longitud máxima de la descripción del cobro que acepta Openpay. */
    static final int MAX_DESCRIPCION = 250;
    /** Longitud máxima del nombre del cliente que acepta Openpay. */
    static final int MAX_NOMBRE = 100;
    private static final String MOTIVO_RECHAZADO = "El cobro no se pudo completar";
    private static final String MOTIVO_REVERTIDO = "El cobro fue revertido por la pasarela";
    /** Apellido que se envía cuando el nombre del cliente trae una sola palabra: Openpay exige nombre y apellido. */
    static final String APELLIDO_GENERICO = "CrediYa";
    /** Nombre que se envía cuando el token del cliente no trae el suyo (junto con {@link #APELLIDO_GENERICO}). */
    static final String NOMBRE_SIN_DATOS = "Cliente";
    /** Cuántos cobros por intento se piden a Openpay; un intento rara vez tiene más que unos pocos reintentos. */
    static final int MAX_COBROS_CONSULTADOS = 20;
    /** Zona horaria con que se formatean los plazos que se envían a Openpay (Colombia, UTC-5 todo el año). */
    static final ZoneId ZONA_COLOMBIA = ZoneId.of("America/Bogota");
    /** Formato de {@code expiration_date}, tal como lo muestra la documentación de Openpay: {@code 2026-10-31 18:31}. */
    private static final DateTimeFormatter FORMATO_CIERRE_PAGINA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** Formato alterno del {@code due_date} que devuelve Openpay: el desfase sin dos puntos ({@code -0500}). */
    private static final DateTimeFormatter FORMATO_PLAZO_SIN_DOS_PUNTOS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]XX");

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
        String cuerpoRespuesta = ejecutar("crear la página de pago", () -> cliente.post()
                .uri("/v1/{merchantId}/checkouts", merchantId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpoDeLaPagina(solicitud))
                .retrieve()
                .body(String.class));
        JsonNode respuesta = leer(cuerpoRespuesta);
        String id = texto(respuesta.path("id"));
        String url = texto(respuesta.path("checkout_link"));
        if (id == null || url == null) {
            LOG.warn("Openpay respondió al crear la página de pago sin identificador o sin enlace de pago");
            throw new PasarelaNoDisponibleException();
        }
        return new CobroCreado(id, url);
    }

    @Override
    public ResultadoCobro consultarCobro(IntentoPagoId referencia) {
        String cuerpoRespuesta = ejecutar("consultar los cobros", () -> cliente.get()
                .uri("/v1/{merchantId}/charges?order_id={orderId}&limit={limite}", merchantId, referencia.toString(),
                        MAX_COBROS_CONSULTADOS)
                .retrieve()
                .body(String.class));
        JsonNode cobros = leer(cuerpoRespuesta);
        if (!cobros.isArray()) {
            LOG.warn("Openpay respondió a la consulta de cobros con algo que no es una lista");
            throw new PasarelaNoDisponibleException();
        }
        return resumir(cobros);
    }

    /**
     * Cierra la página de pago marcándola como {@code expired}, con un cuerpo {@code {}} (sin cuerpo, Openpay responde
     * HTTP 400, error 1001).
     *
     * <p>Se usa {@code expired} y <b>no</b> {@code cancelled}. Con {@code cancelled} la página se cierra para las
     * visitas nuevas, pero una pestaña antigua que ya estaba en el último paso todavía puede abrir un cobro (en el
     * <i>sandbox</i> se vio un cobro de tarjeta {@code charge_pending} y uno en tienda {@code in_progress} en páginas
     * canceladas), así que se podría cobrar dos veces. Con {@code expired}, esa pestaña también es rechazada.
     *
     * <p>Esta operación no está en la documentación de Openpay; existe en sus SDK oficiales de Node y .NET
     * ({@code Checkouts.update} y {@code UpdateCheckout}).
     *
     * <p>Openpay responde HTTP 400 si la página ya estaba vencida o cancelada, o si no admite cambios. En ese caso se
     * consulta la página: solo si figura {@code expired} o {@code cancelled} se da por cerrada. Un HTTP 404 significa
     * que el identificador no es de una página.
     */
    @Override
    public boolean cerrarPagina(String transaccionId) {
        String accion = "cerrar la página de pago";
        return ejecutar(accion, () -> {
            try {
                String cuerpoRespuesta = cliente.put()
                        .uri("/v1/{merchantId}/checkouts/{checkoutId}?status=expired", merchantId, transaccionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of())
                        .retrieve()
                        .body(String.class);
                return "expired".equals(texto(leer(cuerpoRespuesta).path("status")));
            } catch (HttpClientErrorException.NotFound e) {
                registrarErrorHttp(accion, e);
                return false;
            } catch (HttpClientErrorException.BadRequest e) {
                registrarErrorHttp(accion, e);
                String estado = estadoDeLaPagina(transaccionId);
                return "expired".equals(estado) || "cancelled".equals(estado);
            }
        });
    }

    /** El {@code status} de una página de pago ({@code available}, {@code expired}…), o {@code null} si no lo trae. */
    private String estadoDeLaPagina(String transaccionId) {
        String cuerpoRespuesta = ejecutar("consultar la página de pago", () -> cliente.get()
                .uri("/v1/{merchantId}/checkouts/{checkoutId}", merchantId, transaccionId)
                .retrieve()
                .body(String.class));
        return texto(leer(cuerpoRespuesta).path("status"));
    }

    /**
     * Resume los cobros de un intento (Openpay los devuelve del más nuevo al más viejo) en un solo resultado:
     * <ol>
     *   <li>algún cobro {@code completed}: APROBADO;</li>
     *   <li>si no, algún cobro {@code refunded} o {@code chargeback_accepted}: RECHAZADO (revertido);</li>
     *   <li>si no, algún cobro en curso ({@code in_progress}, {@code charge_pending}, {@code chargeback_pending} o un
     *       estado que no se conoce, con un aviso): EN_PROCESO; si es un cobro en tienda, con su {@code due_date};</li>
     *   <li>si no (ningún cobro, o solo {@code failed} o {@code cancelled}): PENDIENTE. Un intento fallido no cierra
     *       el intento de pago: el cliente puede reintentar en la misma página hasta que venza. Si hubo fallos, el
     *       motivo es el mensaje del más reciente.</li>
     * </ol>
     */
    private ResultadoCobro resumir(JsonNode cobros) {
        boolean enCurso = false;
        boolean revertido = false;
        boolean huboFallos = false;
        String motivoFallo = null;
        Instant plazoEfectivo = null;
        for (JsonNode cobro : cobros) {
            String estado = texto(cobro.path("status"));
            if ("completed".equals(estado)) {
                LOG.info("Openpay informa un cobro completado (cobro {})", texto(cobro.path("id")));
                return new ResultadoCobro(EstadoCobro.APROBADO, null);
            }
            if (estado == null) {
                LOG.warn("Openpay devolvió un cobro sin estado; se trata como un pago en curso");
                enCurso = true;
                continue;
            }
            switch (estado) {
                case "refunded", "chargeback_accepted" -> revertido = true;
                case "failed", "cancelled" -> {
                    // La lista viene del más nuevo al más viejo: el primer fallo es el más reciente.
                    if (!huboFallos) {
                        motivoFallo = texto(cobro.path("error_message"));
                    }
                    huboFallos = true;
                }
                case "in_progress", "charge_pending", "chargeback_pending" -> {
                    enCurso = true;
                    if (plazoEfectivo == null && "store".equals(texto(cobro.path("method")))) {
                        plazoEfectivo = plazoDelCobro(cobro);
                    }
                }
                default -> {
                    LOG.warn("Openpay devolvió un estado de cobro desconocido ({}); se trata como un pago en curso",
                            estado);
                    enCurso = true;
                }
            }
        }
        if (revertido) {
            return new ResultadoCobro(EstadoCobro.RECHAZADO, MOTIVO_REVERTIDO);
        }
        if (enCurso) {
            return new ResultadoCobro(EstadoCobro.EN_PROCESO, null, plazoEfectivo);
        }
        if (huboFallos) {
            return new ResultadoCobro(EstadoCobro.PENDIENTE, motivoFallo != null ? motivoFallo : MOTIVO_RECHAZADO);
        }
        return new ResultadoCobro(EstadoCobro.PENDIENTE, null);
    }

    /** El {@code due_date} de un cobro en tienda, o {@code null} (con un aviso) si falta o no se puede interpretar. */
    private static Instant plazoDelCobro(JsonNode cobro) {
        String texto = texto(cobro.path("due_date"));
        if (texto == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(texto).toInstant();
        } catch (DateTimeParseException conDosPuntos) {
            try {
                return OffsetDateTime.parse(texto, FORMATO_PLAZO_SIN_DOS_PUNTOS).toInstant();
            } catch (DateTimeParseException ignorada) {
                LOG.warn("Openpay devolvió un due_date que no se pudo interpretar; se ignora");
                return null;
            }
        }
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
     * Cuerpo JSON de la página de pago. {@code amount} sale en pesos enteros, redondeado hacia arriba (véase
     * {@link #montoEnPesosEnteros(BigDecimal)}). El plazo lo calcula la aplicación y aquí solo se le da el formato que
     * pide Openpay, en hora de Colombia:
     * <ul>
     *   <li>{@code expiration_date}: cuándo se cierra la página, {@code yyyy-MM-dd HH:mm}; se truncan los segundos para
     *       que la página nunca cierre después que el intento. Es también el plazo para pagar en efectivo: Openpay lo
     *       muestra como «Paga antes de» y el cobro en tienda lo informa como su {@code due_date}.</li>
     * </ul>
     *
     * <p>No se envía {@code due_date}: la API de checkouts lo rechaza con HTTP 400 (error 1001), igual que cualquier
     * campo que no conoce (comprobado en el sandbox real).
     */
    private Map<String, Object> cuerpoDeLaPagina(SolicitudCobro solicitud) {
        String[] nombreCompleto = nombreYApellido(solicitud.pagador().nombre());
        Map<String, Object> datosCliente = new LinkedHashMap<>();
        datosCliente.put("name", nombreCompleto[0]);
        datosCliente.put("last_name", nombreCompleto[1]);
        datosCliente.put("email", correoDelCliente(solicitud.pagador().clienteId().valor(), dominioCorreoClientes));

        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("amount", montoEnPesosEnteros(solicitud.valor().valor()));
        cuerpo.put("currency", "COP");
        cuerpo.put("iva", "0");
        cuerpo.put("description", recortar(solicitud.descripcion(), MAX_DESCRIPCION));
        cuerpo.put("order_id", solicitud.referencia().toString());
        cuerpo.put("redirect_url", solicitud.urlRetorno());
        cuerpo.put("customer", datosCliente);
        cuerpo.put("expiration_date", FORMATO_CIERRE_PAGINA.format(
                solicitud.cierraPagina().atZone(ZONA_COLOMBIA)));
        cuerpo.put("send_email", "false");
        return cuerpo;
    }

    /**
     * Separa el nombre completo del token en nombre y apellido, que Openpay pide por separado: el nombre es la primera
     * palabra y el apellido el resto. Con una sola palabra, el apellido es {@value #APELLIDO_GENERICO}; sin nombre, se
     * usa {@value #NOMBRE_SIN_DATOS} {@value #APELLIDO_GENERICO}. Cada parte se recorta al máximo de Openpay.
     */
    static String[] nombreYApellido(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return new String[] {NOMBRE_SIN_DATOS, APELLIDO_GENERICO};
        }
        String[] partes = nombre.strip().split("\\s+", 2);
        String apellido = partes.length > 1 ? partes[1].replaceAll("\\s+", " ") : APELLIDO_GENERICO;
        return new String[] {recortar(partes[0], MAX_NOMBRE), recortar(apellido, MAX_NOMBRE)};
    }

    /**
     * Correo sintético {@code <cliente>@<dominio>}: el token no trae correo y Openpay lo exige. Los caracteres que
     * no son válidos en la parte local se cambian por guiones. Con {@code send_email=false} nunca se envía nada a
     * esa dirección. También lo usa {@link OpenpayTarjetasAdapter} para crear al cliente en Openpay.
     */
    static String correoDelCliente(String clienteId, String dominioCorreoClientes) {
        String local = clienteId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._+-]", "-");
        return local + "@" + dominioCorreoClientes;
    }

    static String recortar(String texto, int maximo) {
        if (texto == null) {
            return "";
        }
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }

    // ---- Ejecución y manejo de errores ----

    /** Una llamada HTTP a Openpay que devuelve lo que se necesita de su respuesta (casi siempre, el cuerpo). */
    @FunctionalInterface
    private interface Llamada<T> {
        T ejecutar();
    }

    /**
     * Ejecuta la llamada y traduce cualquier fallo a {@link PasarelaNoDisponibleException}. Un error HTTP se registra
     * con los campos del objeto de error de Openpay (sin encabezados ni llaves); un fallo de red o de tiempo se
     * registra con el tipo de excepción y se conserva como causa.
     */
    private <T> T ejecutar(String accion, Llamada<T> llamada) {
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
    static void registrarErrorHttp(String accion, RestClientResponseException e) {
        String codigo = null;
        String descripcion = null;
        String peticion = null;
        try {
            JsonNode error = JSON.readTree(e.getResponseBodyAsString());
            // Openpay envía error_code como número; se acepta también como texto.
            JsonNode nodoCodigo = error.path("error_code");
            codigo = nodoCodigo.isNumber() ? nodoCodigo.asString() : texto(nodoCodigo);
            descripcion = texto(error.path("description"));
            peticion = texto(error.path("request_id"));
        } catch (RuntimeException ignorada) {
            // El cuerpo no es el objeto de error de Openpay (por ejemplo, una página HTML de un proxy): solo se
            // registra el estado HTTP.
        }
        LOG.warn("Openpay respondió HTTP {} al {}: error_code={}, description={}, request_id={}",
                e.getStatusCode().value(), accion, codigo, descripcion, peticion);
    }

    static JsonNode leer(String cuerpo) {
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
    static String texto(JsonNode nodo) {
        if (nodo == null || !nodo.isString()) {
            return null;
        }
        String valor = nodo.asString();
        return valor.isBlank() ? null : valor;
    }

    // ---- Configuración ----

    /** Fabrica de peticiones del JDK con los tiempos de conexión y de lectura configurados. */
    static JdkClientHttpRequestFactory fabricaConTiempos(OpenpayProperties propiedades) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(propiedades.tiempoConexion()).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(propiedades.tiempoLectura());
        return fabrica;
    }

    /**
     * Falla al arrancar si la configuración de Openpay es inutilizable. Los mensajes nombran la variable de entorno
     * que hay que revisar y nunca incluyen los valores.
     */
    static void validar(OpenpayProperties propiedades) {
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
