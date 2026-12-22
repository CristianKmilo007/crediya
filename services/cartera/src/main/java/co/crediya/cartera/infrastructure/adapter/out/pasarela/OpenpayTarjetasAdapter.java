package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.JSON;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.correoDelCliente;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.leer;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.montoEnPesosEnteros;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.nombreYApellido;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.recortar;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.registrarErrorHttp;
import static co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayPasarelaAdapter.texto;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.Tarjeta;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * Adaptador de salida: implementa {@link TarjetasPasarelaPort} con la API de clientes y tarjetas de Openpay Colombia.
 *
 * <p>Solo existe con {@code crediya.pagos.pasarela=openpay}. Se autentica como {@link OpenpayPasarelaAdapter}: HTTP
 * Basic con la llave privada como usuario y contraseña vacía. Usa estas llamadas, todas bajo
 * {@code /v1/{merchantId}/customers}:
 * <ul>
 *   <li>{@code POST /customers}: crea al cliente ({@code requires_account=false}), con el identificador de CrediYa como
 *       {@code external_id}. Si ya existe, Openpay responde 409 con el error 2003 y el cliente se busca con
 *       {@code GET /customers?external_id=};</li>
 *   <li>{@code POST /customers/{id}/cards}: guarda la tarjeta que corresponde a un token ({@code token_id}) y a la sesión
 *       del dispositivo ({@code device_session_id});</li>
 *   <li>{@code GET /customers/{id}/cards}: lista las tarjetas;</li>
 *   <li>{@code GET /customers/{id}/cards/{tarjeta}}: busca una tarjeta (404 con el error 1005 si no existe);</li>
 *   <li>{@code DELETE /customers/{id}/cards/{tarjeta}}: borra una tarjeta (cualquier 404 es una tarjeta que no existe);</li>
 *   <li>{@code POST /customers/{id}/charges}: cobra una cuota a una tarjeta guardada ({@code method=card} y
 *       {@code source_id}). Ver {@link #cobrarConTarjeta}.</li>
 * </ul>
 * Todos los identificadores van como variables de la plantilla de la URL, que Spring codifica: nunca se arma una URL
 * pegando texto.
 *
 * <p>Seguridad: el número de la tarjeta nunca llega aquí (solo el token) y no se registra ningún cuerpo, token, sesión de
 * dispositivo ni llave. De un error de Openpay se registra, a nivel WARN, el estado, el código, la descripción y el
 * identificador de la petición.
 *
 * <p>Los errores de Openpay se traducen a excepciones de negocio según su código ({@code error_code}); los tiempos
 * agotados, los errores 5xx, los de red y cualquier código que no se conozca se traducen a
 * {@link PasarelaNoDisponibleException}. La respuesta de una tarjeta se lee con tolerancia: cualquier campo puede faltar.
 */
@Component
@ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
class OpenpayTarjetasAdapter implements TarjetasPasarelaPort {

    private static final Logger LOG = LoggerFactory.getLogger(OpenpayTarjetasAdapter.class);

    /** Cuántas tarjetas se piden a Openpay al listar (valor comprobado en el sandbox real). */
    static final int MAX_TARJETAS = 10;

    /** Errores de Openpay que significan «el token no sirve» al guardar una tarjeta (no está documentado cuáles son). */
    private static final int ERROR_PETICION_INVALIDA = 1001;
    private static final int ERROR_NO_AUTORIZADO_O_DATO_INVALIDO = 1003;
    private static final int ERROR_NO_ENCONTRADO = 1005;
    private static final int ERROR_CLIENTE_EXTERNO_REPETIDO = 2003;
    private static final int ERROR_TARJETA_YA_GUARDADA = 2002;
    private static final int ERROR_NUMERO_INVALIDO = 2004;
    private static final int ERROR_TARJETA_VENCIDA = 2005;
    private static final int ERROR_CVV_INVALIDO = 2006;
    private static final int ERROR_CVV_INVALIDO_ALTERNO = 2009;
    private static final int ERROR_TARJETA_DE_PRUEBA = 2007;

    static final String MENSAJE_YA_GUARDADA = "Esta tarjeta ya está guardada.";
    static final String MENSAJE_NUMERO_INVALIDO = "El número de la tarjeta no es válido.";
    static final String MENSAJE_TARJETA_DE_PRUEBA = "Esta tarjeta no se puede usar en este ambiente.";
    static final String MENSAJE_VENCIDA = "La tarjeta está vencida.";
    static final String MENSAJE_CVV_INVALIDO = "El código de seguridad de la tarjeta no es válido.";
    static final String MENSAJE_RECHAZADA = "El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.";
    static final String MENSAJE_TOKEN_INVALIDO = "No se pudo leer la tarjeta. Escríbala de nuevo e intente otra vez.";
    static final String MENSAJE_NO_ENCONTRADA = "No se encontró la tarjeta.";

    /** Motivos que se le muestran al cliente cuando el cobro con una tarjeta guardada se rechaza. */
    static final String MOTIVO_BANCO_RECHAZO = "El banco rechazó la tarjeta.";
    static final String MOTIVO_SIN_FONDOS = "La tarjeta no tiene fondos suficientes.";
    static final String MOTIVO_AUTORIZAR_CON_EL_BANCO = "Su banco pide autorizar este pago. Comuníquese con su banco.";
    static final String MOTIVO_3D_SECURE_FALLIDO = "No se pudo verificar la tarjeta con su banco.";
    static final String MOTIVO_RECHAZO_GENERICO = "Openpay rechazó el pago.";
    private static final int ERROR_3D_SECURE_FALLIDO = 2010;
    private static final int ERROR_SIN_FONDOS = 3003;
    private static final int ERROR_AUTORIZACION_DEL_BANCO = 3012;

    private final String merchantId;
    private final String dominioCorreoClientes;
    private final RestClient cliente;

    /** Constructor de producción: arma el cliente HTTP con los tiempos de conexión y de lectura configurados. */
    @Autowired
    OpenpayTarjetasAdapter(OpenpayProperties propiedades) {
        this(propiedades, RestClient.builder().requestFactory(OpenpayPasarelaAdapter.fabricaConTiempos(propiedades)));
    }

    /**
     * Constructor con un {@link RestClient.Builder} ya preparado. Lo usan las pruebas para enlazar un servidor simulado
     * ({@code MockRestServiceServer}) y así no llamar nunca a Openpay de verdad.
     */
    OpenpayTarjetasAdapter(OpenpayProperties propiedades, RestClient.Builder constructor) {
        OpenpayPasarelaAdapter.validar(propiedades);
        this.merchantId = propiedades.merchantId();
        this.dominioCorreoClientes = propiedades.dominioCorreoClientes();
        this.cliente = constructor
                .baseUrl(propiedades.urlBase())
                .defaultHeaders(cabeceras -> {
                    // Basic: la llave privada es el usuario y la contraseña va vacía.
                    cabeceras.setBasicAuth(propiedades.privateKey(), "");
                    cabeceras.setAccept(List.of(MediaType.APPLICATION_JSON));
                })
                .build();
    }

    @Override
    public String nombre() {
        return OpenpayPasarelaAdapter.NOMBRE;
    }

    // ---- Cliente ----

    @Override
    public String crearOBuscarCliente(ClienteId clienteId, String nombreCliente) {
        String externo = clienteId.valor();
        try {
            String cuerpo = ejecutar("crear el cliente", () -> cliente.post()
                    .uri("/v1/{merchantId}/customers", merchantId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpoDelCliente(externo, nombreCliente))
                    .retrieve()
                    .body(String.class), codigo -> codigo == ERROR_CLIENTE_EXTERNO_REPETIDO
                    ? new ClienteYaExiste() : new PasarelaNoDisponibleException());
            return idDelCliente(leer(cuerpo));
        } catch (ClienteYaExiste yaExiste) {
            // Otra petición (o un intento anterior que no llegó a registrarse) ya lo creó: se busca por external_id.
            return buscarCliente(externo);
        }
    }

    /**
     * Cuerpo del cliente: nombre, apellido y correo sintético se arman igual que en el cliente de la página de pago
     * ({@link OpenpayPasarelaAdapter}). {@code requires_account=false}: no se le abre una cuenta de saldo.
     */
    private Map<String, Object> cuerpoDelCliente(String externo, String nombreCliente) {
        String[] nombreCompleto = nombreYApellido(nombreCliente);
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", nombreCompleto[0]);
        cuerpo.put("last_name", nombreCompleto[1]);
        cuerpo.put("email", correoDelCliente(externo, dominioCorreoClientes));
        cuerpo.put("requires_account", false);
        cuerpo.put("external_id", externo);
        return cuerpo;
    }

    private String buscarCliente(String externo) {
        String cuerpo = ejecutar("buscar el cliente", () -> cliente.get()
                .uri("/v1/{merchantId}/customers?external_id={externo}", merchantId, externo)
                .retrieve()
                .body(String.class), codigo -> new PasarelaNoDisponibleException());
        JsonNode clientes = leer(cuerpo);
        if (clientes.isArray()) {
            for (JsonNode candidato : clientes) {
                // Se exige que la referencia coincida: nunca se toma el primer cliente que devuelva la lista.
                if (externo.equals(texto(candidato.path("external_id")))) {
                    return idDelCliente(candidato);
                }
            }
        }
        LOG.warn("Openpay informó que el cliente ya existe, pero la búsqueda por external_id no lo devolvió");
        throw new PasarelaNoDisponibleException();
    }

    private static String idDelCliente(JsonNode cliente) {
        String id = texto(cliente.path("id"));
        if (id == null) {
            LOG.warn("Openpay respondió sin el identificador del cliente");
            throw new PasarelaNoDisponibleException();
        }
        return id;
    }

    // ---- Tarjetas ----

    @Override
    public Tarjeta guardarTarjeta(String clientePasarelaId, String tokenId, String deviceSessionId) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("token_id", tokenId);
        cuerpo.put("device_session_id", deviceSessionId);
        String respuesta = ejecutar("guardar la tarjeta", () -> cliente.post()
                .uri("/v1/{merchantId}/customers/{clienteId}/cards", merchantId, clientePasarelaId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo)
                .retrieve()
                .body(String.class), OpenpayTarjetasAdapter::errorAlGuardar);
        Tarjeta tarjeta = aTarjeta(leer(respuesta));
        if (tarjeta == null) {
            LOG.warn("Openpay respondió al guardar la tarjeta sin el identificador de la tarjeta");
            throw new PasarelaNoDisponibleException();
        }
        return tarjeta;
    }

    /** Traduce el código de error de Openpay al guardar una tarjeta. */
    private static RuntimeException errorAlGuardar(int codigo) {
        return switch (codigo) {
            case ERROR_TARJETA_YA_GUARDADA ->
                    new ConflictoDeEstadoException(CodigoError.TARJETA_YA_GUARDADA, MENSAJE_YA_GUARDADA);
            case ERROR_NUMERO_INVALIDO ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_NUMERO_INVALIDO, MENSAJE_NUMERO_INVALIDO);
            case ERROR_TARJETA_DE_PRUEBA ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_NUMERO_INVALIDO, MENSAJE_TARJETA_DE_PRUEBA);
            case ERROR_TARJETA_VENCIDA ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_VENCIDA, MENSAJE_VENCIDA);
            case ERROR_CVV_INVALIDO, ERROR_CVV_INVALIDO_ALTERNO ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_CVV_INVALIDO, MENSAJE_CVV_INVALIDO);
            // El banco rechazó la tarjeta (HTTP 402): 3001 a 3005 y 3009 a 3012.
            case 3001, 3002, 3003, 3004, 3005, 3009, 3010, 3011, 3012 ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_RECHAZADA, MENSAJE_RECHAZADA);
            // Un token inválido o ya usado no está documentado: se tratan como token inválido los errores genéricos.
            case ERROR_PETICION_INVALIDA, ERROR_NO_AUTORIZADO_O_DATO_INVALIDO, ERROR_NO_ENCONTRADO ->
                    new ReglaDeNegocioException(CodigoError.TARJETA_TOKEN_INVALIDO, MENSAJE_TOKEN_INVALIDO);
            default -> new PasarelaNoDisponibleException();
        };
    }

    @Override
    public List<Tarjeta> listarTarjetas(String clientePasarelaId) {
        String cuerpo = ejecutar("listar las tarjetas", () -> cliente.get()
                .uri("/v1/{merchantId}/customers/{clienteId}/cards?offset=0&limit={limite}", merchantId,
                        clientePasarelaId, MAX_TARJETAS)
                .retrieve()
                .body(String.class), codigo -> new PasarelaNoDisponibleException());
        JsonNode tarjetas = leer(cuerpo);
        if (!tarjetas.isArray()) {
            LOG.warn("Openpay respondió a la lista de tarjetas con algo que no es una lista");
            throw new PasarelaNoDisponibleException();
        }
        List<Tarjeta> resultado = new ArrayList<>();
        for (JsonNode nodo : tarjetas) {
            Tarjeta tarjeta = aTarjeta(nodo);
            if (tarjeta != null) {
                resultado.add(tarjeta);
            }
        }
        return resultado;
    }

    @Override
    public void eliminarTarjeta(String clientePasarelaId, String tarjetaId) {
        ejecutar("borrar la tarjeta", () -> cliente.delete()
                .uri("/v1/{merchantId}/customers/{clienteId}/cards/{tarjetaId}", merchantId, clientePasarelaId,
                        tarjetaId)
                .retrieve()
                .toBodilessEntity(), (estado, codigo) -> estado == 404
                // Cualquier 404 es una tarjeta que no existe: con el error 1005, con otro código o sin cuerpo.
                ? new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA, MENSAJE_NO_ENCONTRADA)
                : new PasarelaNoDisponibleException());
    }

    @Override
    public Optional<Tarjeta> buscarTarjeta(String clientePasarelaId, String tarjetaId) {
        try {
            String cuerpo = ejecutar("buscar la tarjeta", () -> cliente.get()
                    .uri("/v1/{merchantId}/customers/{clienteId}/cards/{tarjetaId}", merchantId, clientePasarelaId,
                            tarjetaId)
                    .retrieve()
                    .body(String.class), codigo -> codigo == ERROR_NO_ENCONTRADO
                    ? new TarjetaInexistente() : new PasarelaNoDisponibleException());
            Tarjeta tarjeta = aTarjeta(leer(cuerpo));
            if (tarjeta == null) {
                LOG.warn("Openpay respondió al buscar la tarjeta sin el identificador de la tarjeta");
                throw new PasarelaNoDisponibleException();
            }
            return Optional.of(tarjeta);
        } catch (TarjetaInexistente inexistente) {
            return Optional.empty();
        }
    }

    // ---- Cobro con tarjeta guardada ----

    /**
     * Cobra con {@code POST /customers/{id}/charges}. El cuerpo lleva exactamente estos campos y ninguno más (Openpay
     * rechaza con 400 los que no conoce): {@code method=card}, {@code source_id}, {@code amount} (pesos enteros,
     * redondeado hacia arriba), {@code currency}, {@code iva}, {@code description}, {@code order_id} (el intento),
     * {@code device_session_id} (obligatorio) y {@code redirect_url}. No se envía {@code use_3d_secure} ni
     * {@code customer}: el cobro va por el cliente de la URL.
     *
     * <p>Cómo se traduce la respuesta:
     * <ul>
     *   <li>{@code completed}: COMPLETADO; {@code in_progress} o {@code charge_pending}: EN_CURSO, con la URL del 3D
     *       Secure si {@code payment_method.url} es una dirección https; {@code failed} o {@code cancelled}: RECHAZADO;</li>
     *   <li>HTTP 402 o 412 (el banco rechazó): RECHAZADO con el motivo que corresponde al {@code error_code};
     *       404/1005 o 422/1003 (la tarjeta ya no existe): RECHAZADO «No se encontró la tarjeta.»;</li>
     *   <li>tiempo agotado, error de red, 5xx, respuesta vacía o ilegible, o un estado desconocido: INCIERTO, porque
     *       Openpay pudo haber cobrado;</li>
     *   <li>cualquier otro error 4xx (solicitud mal formada, llave inválida): {@link PasarelaNoDisponibleException}; no
     *       se cobró nada.</li>
     * </ul>
     * No se registra el cuerpo de la petición ni de la respuesta: llevan la tarjeta y la sesión del dispositivo.
     */
    @Override
    public ResultadoCobroConTarjeta cobrarConTarjeta(String clientePasarelaId, SolicitudCobroConTarjeta solicitud) {
        String respuesta;
        try {
            respuesta = cliente.post()
                    .uri("/v1/{merchantId}/customers/{clienteId}/charges", merchantId, clientePasarelaId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpoDelCobro(solicitud))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            registrarErrorHttp("cobrar con la tarjeta guardada", e);
            return resultadoDeUnError(e);
        } catch (RestClientException e) {
            // Tiempo agotado o fallo de red: el cobro pudo haberse hecho. Quien llama debe preguntarle a Openpay.
            LOG.warn("No se supo el resultado del cobro con tarjeta en Openpay: {}", e.getClass().getSimpleName());
            return incierto(null);
        }
        JsonNode cobro;
        try {
            cobro = leer(respuesta);
        } catch (PasarelaNoDisponibleException ilegible) {
            // Respondió 2xx pero sin un cuerpo útil: el cobro pudo haberse hecho.
            return incierto(null);
        }
        return resultadoDelCobro(cobro);
    }

    private Map<String, Object> cuerpoDelCobro(SolicitudCobroConTarjeta solicitud) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("method", "card");
        cuerpo.put("source_id", solicitud.tarjetaId());
        cuerpo.put("amount", montoEnPesosEnteros(solicitud.valor().valor()));
        cuerpo.put("currency", "COP");
        cuerpo.put("iva", "0");
        cuerpo.put("description", recortar(solicitud.descripcion(), OpenpayPasarelaAdapter.MAX_DESCRIPCION));
        cuerpo.put("order_id", solicitud.referencia().toString());
        cuerpo.put("device_session_id", solicitud.deviceSessionId());
        cuerpo.put("redirect_url", solicitud.urlRetorno());
        return cuerpo;
    }

    /** Traduce el estado del cobro que Openpay devolvió con HTTP 2xx. */
    private static ResultadoCobroConTarjeta resultadoDelCobro(JsonNode cobro) {
        String id = texto(cobro.path("id"));
        String estado = texto(cobro.path("status"));
        if (estado == null) {
            LOG.warn("Openpay respondió al cobro con tarjeta sin estado");
            return incierto(id);
        }
        switch (estado) {
            case "completed":
                return new ResultadoCobroConTarjeta(Resultado.COMPLETADO, id, null, null);
            case "in_progress", "charge_pending":
                return new ResultadoCobroConTarjeta(Resultado.EN_CURSO, id, urlSegura(cobro), null);
            case "failed", "cancelled": {
                JsonNode codigo = cobro.path("error_code");
                return new ResultadoCobroConTarjeta(Resultado.RECHAZADO, id, null,
                        motivoDeRechazo(codigo.isNumber() ? codigo.asInt() : 0));
            }
            default:
                LOG.warn("Openpay respondió al cobro con tarjeta con un estado desconocido ({})", estado);
                return incierto(id);
        }
    }

    /** La URL del 3D Secure, solo si es https y cabe en la columna del intento; si no, {@code null}. */
    private static String urlSegura(JsonNode cobro) {
        String url = texto(cobro.path("payment_method").path("url"));
        if (url == null || !url.startsWith("https://") || url.length() > IntentoPago.MAX_URL_PAGO) {
            return null;
        }
        return url;
    }

    /** Traduce un error HTTP del cobro: rechazo del banco, tarjeta inexistente, error del servidor u otro. */
    private static ResultadoCobroConTarjeta resultadoDeUnError(RestClientResponseException e) {
        int estado = e.getStatusCode().value();
        if (e.getStatusCode().is5xxServerError()) {
            return incierto(null);
        }
        int codigo = codigoDeError(e);
        if (estado == 402 || estado == 412) {
            return new ResultadoCobroConTarjeta(Resultado.RECHAZADO, null, null, motivoDeRechazo(codigo));
        }
        if ((estado == 404 && codigo == ERROR_NO_ENCONTRADO)
                || (estado == 422 && codigo == ERROR_NO_AUTORIZADO_O_DATO_INVALIDO)) {
            // La tarjeta se borró entre la comprobación y el cobro.
            return new ResultadoCobroConTarjeta(Resultado.RECHAZADO, null, null, MENSAJE_NO_ENCONTRADA);
        }
        // Una solicitud que Openpay no acepta (mal formada, llave inválida...): no se cobró nada.
        throw new PasarelaNoDisponibleException();
    }

    private static ResultadoCobroConTarjeta incierto(String id) {
        return new ResultadoCobroConTarjeta(Resultado.INCIERTO, id, null, null);
    }

    /** El motivo, en español y corto, que corresponde al {@code error_code} de un rechazo (0 si no se conoce). */
    static String motivoDeRechazo(int codigo) {
        return switch (codigo) {
            case 3001, 3004, 3005, 3009, 3010, 3011 -> MOTIVO_BANCO_RECHAZO;
            case 3002 -> MENSAJE_VENCIDA;
            case ERROR_SIN_FONDOS -> MOTIVO_SIN_FONDOS;
            case ERROR_AUTORIZACION_DEL_BANCO -> MOTIVO_AUTORIZAR_CON_EL_BANCO;
            case ERROR_3D_SECURE_FALLIDO -> MOTIVO_3D_SECURE_FALLIDO;
            default -> MOTIVO_RECHAZO_GENERICO;
        };
    }

    /**
     * La tarjeta que describe el JSON de Openpay, o {@code null} si no trae identificador. Cualquier otro campo puede
     * faltar o ser nulo. La terminación son los últimos 4 caracteres del número enmascarado; marca y tipo se pasan a
     * minúsculas.
     */
    static Tarjeta aTarjeta(JsonNode nodo) {
        String id = texto(nodo.path("id"));
        if (id == null) {
            return null;
        }
        String numero = texto(nodo.path("card_number"));
        String terminacion = numero != null && numero.length() >= 4 ? numero.substring(numero.length() - 4) : null;
        return new Tarjeta(id, minusculas(texto(nodo.path("brand"))), terminacion, texto(nodo.path("holder_name")),
                valor(nodo.path("expiration_month")), valor(nodo.path("expiration_year")),
                texto(nodo.path("bank_name")), minusculas(texto(nodo.path("type"))));
    }

    private static String minusculas(String texto) {
        return texto == null ? null : texto.toLowerCase(Locale.ROOT);
    }

    /** El texto del nodo o, si es un número (Openpay puede enviar el mes y el año como número), su texto; si no, nulo. */
    private static String valor(JsonNode nodo) {
        if (nodo != null && nodo.isNumber()) {
            return nodo.asString();
        }
        return texto(nodo);
    }

    // ---- Ejecución y manejo de errores ----

    /** La tarjeta no existe (error 1005); solo se usa dentro de este adaptador para devolver vacío. */
    private static final class TarjetaInexistente extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TarjetaInexistente() {
            super("La tarjeta no existe en la pasarela", null, false, false);
        }
    }

    /** El cliente ya existe en Openpay (error 2003); solo se usa dentro de este adaptador para buscarlo. */
    private static final class ClienteYaExiste extends RuntimeException {
        private static final long serialVersionUID = 1L;

        ClienteYaExiste() {
            super("El cliente ya existe en la pasarela", null, false, false);
        }
    }

    /**
     * Ejecuta la llamada y traduce cualquier fallo. Un error HTTP se registra con los campos del objeto de error de
     * Openpay (sin cuerpos de petición, encabezados ni llaves); un error 5xx es siempre
     * {@link PasarelaNoDisponibleException}; con cualquier otro, {@code traductor} decide qué excepción lanzar a partir
     * del {@code error_code} (0 si el cuerpo no lo trae). Un fallo de red o de tiempo se registra con el tipo de
     * excepción y se conserva como causa.
     */
    private <T> T ejecutar(String accion, Supplier<T> llamada, IntFunction<RuntimeException> traductor) {
        return ejecutar(accion, llamada, (estado, codigo) -> traductor.apply(codigo));
    }

    /**
     * Igual que la anterior, pero el traductor también recibe el estado HTTP, para los casos en que el estado decide
     * (por ejemplo, cualquier 404 al borrar una tarjeta).
     */
    private <T> T ejecutar(String accion, Supplier<T> llamada, BiFunction<Integer, Integer, RuntimeException> traductor) {
        try {
            return llamada.get();
        } catch (RestClientResponseException e) {
            registrarErrorHttp(accion, e);
            if (e.getStatusCode().is5xxServerError()) {
                throw new PasarelaNoDisponibleException();
            }
            throw traductor.apply(e.getStatusCode().value(), codigoDeError(e));
        } catch (RestClientException e) {
            LOG.warn("No se pudo {} en Openpay: {}", accion, e.getClass().getSimpleName());
            throw new PasarelaNoDisponibleException(e);
        }
    }

    /** El {@code error_code} del objeto de error de Openpay, o 0 si el cuerpo no lo trae. */
    private static int codigoDeError(RestClientResponseException e) {
        try {
            JsonNode codigo = JSON.readTree(e.getResponseBodyAsString()).path("error_code");
            return codigo.isNumber() ? codigo.asInt() : 0;
        } catch (RuntimeException ignorada) {
            // El cuerpo no es el objeto de error de Openpay (por ejemplo, una página HTML de un proxy).
            return 0;
        }
    }
}
