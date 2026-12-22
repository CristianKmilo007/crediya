package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.Resultado;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.SolicitudCobroConTarjeta;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.Tarjeta;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Pruebas, sin red, del cobro con una tarjeta guardada y de la búsqueda de una tarjeta en {@link OpenpayTarjetasAdapter}:
 * un {@link MockRestServiceServer} reemplaza a Openpay. Comprueban el cuerpo exacto del cobro (y que no lleve
 * {@code use_3d_secure} ni {@code customer}), cómo se traduce cada estado y cada error, y que el registro no contenga la
 * tarjeta, la sesión del dispositivo ni la llave.
 */
class OpenpayCobroConTarjetaAdapterTest {

    private static final String LLAVE = "sk_prueba";
    private static final String BASE = "https://sandbox-api.openpay.co";
    private static final String CLIENTE_OPENPAY = "a3cenmdjsalnukqrulr4";
    private static final String CLIENTE_URL = BASE + "/v1/mprueba/customers/" + CLIENTE_OPENPAY;
    private static final String COBROS = CLIENTE_URL + "/charges";
    private static final String LISTA_DE_TARJETAS = CLIENTE_URL + "/cards?offset=0&limit=10";
    private static final String TARJETA = "k9x2abcsecreta";
    private static final String SESION = "sesion_secreta-123";
    private static final IntentoPagoId INTENTO = IntentoPagoId.nuevo();

    private MockRestServiceServer servidor;
    private OpenpayTarjetasAdapter adaptador;
    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(OpenpayTarjetasAdapter.class);
    private final Logger loggerCompartido = (Logger) LoggerFactory.getLogger(OpenpayPasarelaAdapter.class);

    @BeforeEach
    void preparar() {
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        adaptador = new OpenpayTarjetasAdapter(new OpenpayProperties("mprueba", LLAVE, "pk_prueba", BASE,
                "demo.crediya.test", Duration.ofSeconds(5), Duration.ofSeconds(20)), constructor);
        registro.start();
        logger.addAppender(registro);
        loggerCompartido.addAppender(registro);
    }

    @AfterEach
    void limpiar() {
        logger.detachAppender(registro);
        loggerCompartido.detachAppender(registro);
    }

    private static SolicitudCobroConTarjeta solicitud() {
        return new SolicitudCobroConTarjeta(INTENTO, new Dinero(new BigDecimal("936496.68")),
                "CrediYa - cuota 1 del crédito 0a1b2c3d", TARJETA, SESION,
                "http://sitio.prueba/creditos/pagos/" + INTENTO);
    }

    private ResultadoCobroConTarjeta cobrar() {
        return adaptador.cobrarConTarjeta(CLIENTE_OPENPAY, solicitud());
    }

    private static String error(int http, int codigo, String descripcion) {
        return "{\"category\":\"gateway\",\"description\":\"" + descripcion + "\",\"http_code\":" + http
                + ",\"error_code\":" + codigo + ",\"request_id\":\"req-9\"}";
    }

    private void responderError(HttpStatus estado, int codigo) {
        servidor.expect(requestTo(COBROS)).andRespond(withStatus(estado).contentType(MediaType.APPLICATION_JSON)
                .body(error(estado.value(), codigo, "descripcion " + codigo)));
    }

    // ---- La petición ----

    @Test
    @DisplayName("la petición: POST al cliente de la URL, Basic auth y un cuerpo con exactamente los 9 campos, sin use_3d_secure ni customer")
    void cuerpoExacto() {
        String basic = "Basic " + java.util.Base64.getEncoder()
                .encodeToString((LLAVE + ":").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        servidor.expect(requestTo(COBROS))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", basic))
                .andExpect(jsonPath("$.*", hasSize(9)))
                .andExpect(jsonPath("$.method").value("card"))
                .andExpect(jsonPath("$.source_id").value(TARJETA))
                // 936496.68 se redondea hacia arriba al peso entero, y sale como entero JSON.
                .andExpect(jsonPath("$.amount").value(936497))
                .andExpect(jsonPath("$.currency").value("COP"))
                .andExpect(jsonPath("$.iva").value("0"))
                .andExpect(jsonPath("$.description").value("CrediYa - cuota 1 del crédito 0a1b2c3d"))
                .andExpect(jsonPath("$.order_id").value(INTENTO.toString()))
                .andExpect(jsonPath("$.device_session_id").value(SESION))
                .andExpect(jsonPath("$.redirect_url").value("http://sitio.prueba/creditos/pagos/" + INTENTO))
                .andExpect(jsonPath("$.use_3d_secure").doesNotExist())
                .andExpect(jsonPath("$.customer").doesNotExist())
                .andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"completed\"}", MediaType.APPLICATION_JSON));

        cobrar();

        servidor.verify();
    }

    @Test
    @DisplayName("los identificadores de la URL se codifican como variables de la plantilla")
    void codificaLaUrl() {
        servidor.expect(requestTo(BASE + "/v1/mprueba/customers/a%2Fb%3Fc/charges"))
                .andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"completed\"}", MediaType.APPLICATION_JSON));

        adaptador.cobrarConTarjeta("a/b?c", solicitud());

        servidor.verify();
    }

    // ---- Respuestas 2xx ----

    @Test
    @DisplayName("completed: COMPLETADO con el id del cobro")
    void completado() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess(
                "{\"id\":\"ch1\",\"status\":\"completed\",\"amount\":936497}", MediaType.APPLICATION_JSON));

        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.COMPLETADO, "ch1", null, null));
    }

    @ParameterizedTest
    @CsvSource({"in_progress", "charge_pending"})
    @DisplayName("in_progress o charge_pending con una URL https: EN_CURSO con la URL del 3D Secure")
    void enCursoConUrl(String estado) {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"" + estado
                + "\",\"payment_method\":{\"type\":\"redirect\",\"url\":\"https://banco.prueba/3ds?x=1\"}}",
                MediaType.APPLICATION_JSON));

        assertThat(cobrar()).isEqualTo(
                new ResultadoCobroConTarjeta(Resultado.EN_CURSO, "ch1", "https://banco.prueba/3ds?x=1", null));
    }

    @Test
    @DisplayName("en curso sin URL, con una URL que no es https o demasiado larga: EN_CURSO sin URL")
    void enCursoSinUrlUsable() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"in_progress\"}",
                MediaType.APPLICATION_JSON));
        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.EN_CURSO, "ch1", null, null));

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"charge_pending\","
                + "\"payment_method\":{\"url\":\"http://inseguro.prueba/3ds\"}}", MediaType.APPLICATION_JSON));
        assertThat(cobrar().urlPago()).isNull();

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"charge_pending\","
                + "\"payment_method\":{\"url\":\"https://banco.prueba/" + "x".repeat(500) + "\"}}",
                MediaType.APPLICATION_JSON));
        assertThat(cobrar().urlPago()).isNull();
    }

    @Test
    @DisplayName("failed: RECHAZADO con el motivo del error_code, o el genérico si no lo trae")
    void falloEnLaRespuesta() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess(
                "{\"id\":\"ch1\",\"status\":\"failed\",\"error_code\":3003,\"error_message\":\"insufficient funds\"}",
                MediaType.APPLICATION_JSON));
        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.RECHAZADO, "ch1", null,
                "La tarjeta no tiene fondos suficientes."));

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"failed\"}",
                MediaType.APPLICATION_JSON));
        assertThat(cobrar().motivo()).isEqualTo("Openpay rechazó el pago.");
    }

    @Test
    @DisplayName("un estado desconocido, sin estado, o un cuerpo vacío o ilegible: INCIERTO (Openpay pudo haber cobrado)")
    void respuestasInciertas() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\",\"status\":\"algo_nuevo\"}",
                MediaType.APPLICATION_JSON));
        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.INCIERTO, "ch1", null, null));

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("{\"id\":\"ch1\"}", MediaType.APPLICATION_JSON));
        assertThat(cobrar().resultado()).isEqualTo(Resultado.INCIERTO);

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("", MediaType.APPLICATION_JSON));
        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.INCIERTO, null, null, null));

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("<html>proxy</html>", MediaType.TEXT_HTML));
        assertThat(cobrar().resultado()).isEqualTo(Resultado.INCIERTO);
    }

    // ---- Errores HTTP ----

    @ParameterizedTest
    @CsvSource({
            "402, 3001, El banco rechazó la tarjeta.",
            "402, 3004, El banco rechazó la tarjeta.",
            "402, 3005, El banco rechazó la tarjeta.",
            "402, 3009, El banco rechazó la tarjeta.",
            "402, 3010, El banco rechazó la tarjeta.",
            "402, 3011, El banco rechazó la tarjeta.",
            "402, 3002, La tarjeta está vencida.",
            "402, 3003, La tarjeta no tiene fondos suficientes.",
            "412, 3012, Su banco pide autorizar este pago. Comuníquese con su banco.",
            "402, 2010, No se pudo verificar la tarjeta con su banco.",
            "402, 1007, Openpay rechazó el pago.",
            "402, 1018, Openpay rechazó el pago.",
            "412, 3006, Openpay rechazó el pago.",
            "412, 3008, Openpay rechazó el pago.",
            "412, 1012, Openpay rechazó el pago.",
            "402, 9999, Openpay rechazó el pago."})
    @DisplayName("un rechazo 402 o 412 es RECHAZADO con el motivo que corresponde al error_code (y nunca una excepción)")
    void rechazos(int http, int codigo, String motivo) {
        responderError(HttpStatus.valueOf(http), codigo);

        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.RECHAZADO, null, null, motivo));
    }

    @Test
    @DisplayName("un 402 con un cuerpo que no es el objeto de error también es RECHAZADO genérico")
    void rechazoSinCuerpoDeError() {
        servidor.expect(requestTo(COBROS)).andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED)
                .contentType(MediaType.TEXT_HTML).body("<html>nope</html>"));

        assertThat(cobrar().motivo()).isEqualTo("Openpay rechazó el pago.");
    }

    @Test
    @DisplayName("404/1005 o 422/1003 (la tarjeta se borró entre la comprobación y el cobro): RECHAZADO «No se encontró la tarjeta.»")
    void tarjetaBorrada() {
        responderError(HttpStatus.NOT_FOUND, 1005);
        assertThat(cobrar()).isEqualTo(
                new ResultadoCobroConTarjeta(Resultado.RECHAZADO, null, null, "No se encontró la tarjeta."));

        servidor.reset();
        responderError(HttpStatus.UNPROCESSABLE_CONTENT, 1003);
        assertThat(cobrar().motivo()).isEqualTo("No se encontró la tarjeta.");
    }

    @Test
    @DisplayName("un error 5xx o un fallo de red o de tiempo es INCIERTO: Openpay pudo haber cobrado")
    void erroresAmbiguos() {
        servidor.expect(requestTo(COBROS)).andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.TEXT_HTML).body("<html>502</html>"));
        assertThat(cobrar()).isEqualTo(new ResultadoCobroConTarjeta(Resultado.INCIERTO, null, null, null));

        servidor.reset();
        responderError(HttpStatus.INTERNAL_SERVER_ERROR, 1000);
        assertThat(cobrar().resultado()).isEqualTo(Resultado.INCIERTO);

        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(request -> {
            throw new IOException("Read timed out");
        });
        assertThat(cobrar().resultado()).isEqualTo(Resultado.INCIERTO);
    }

    @Test
    @DisplayName("una solicitud que Openpay no acepta (400 mal formada, 401 llave inválida): PasarelaNoDisponibleException, no se cobró nada")
    void solicitudRechazada() {
        responderError(HttpStatus.BAD_REQUEST, 1001);
        assertThatThrownBy(this::cobrar).isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        responderError(HttpStatus.UNAUTHORIZED, 1002);
        assertThatThrownBy(this::cobrar).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- buscarTarjeta ----

    @Test
    @DisplayName("buscarTarjeta: la busca en la lista del cliente (GET /cards), nunca con GET /cards/{tarjeta}, que Openpay Colombia responde con 404 aunque la tarjeta exista")
    void buscaLaTarjetaEnLaListaDelCliente() {
        servidor.expect(requestTo(LISTA_DE_TARJETAS))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", org.hamcrest.Matchers.containsString("Basic ")))
                .andRespond(withSuccess("[{\"id\":\"otra\",\"card_number\":\"555555XXXXXX4444\",\"brand\":\"MASTERCARD\"},"
                        + "{\"id\":\"k9x2abc\",\"card_number\":\"411111XXXXXX1111\",\"brand\":\"VISA\"}]",
                        MediaType.APPLICATION_JSON));

        Optional<Tarjeta> tarjeta = adaptador.buscarTarjeta(CLIENTE_OPENPAY, "k9x2abc");

        assertThat(tarjeta).isPresent();
        assertThat(tarjeta.get().id()).isEqualTo("k9x2abc");
        assertThat(tarjeta.get().terminacion()).isEqualTo("1111");
        servidor.verify();
    }

    @Test
    @DisplayName("buscarTarjeta: una tarjeta que no está en la lista del cliente es vacío; un error de Openpay o una respuesta que no es una lista es PasarelaNoDisponibleException")
    void buscaUnaTarjetaQueNoEstaEnLaLista() {
        servidor.expect(requestTo(LISTA_DE_TARJETAS))
                .andRespond(withSuccess("[{\"id\":\"otra\",\"brand\":\"VISA\"}]", MediaType.APPLICATION_JSON));
        assertThat(adaptador.buscarTarjeta(CLIENTE_OPENPAY, "nada")).isEmpty();

        servidor.reset();
        servidor.expect(requestTo(LISTA_DE_TARJETAS)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertThat(adaptador.buscarTarjeta(CLIENTE_OPENPAY, "nada")).isEmpty();

        servidor.reset();
        servidor.expect(requestTo(LISTA_DE_TARJETAS))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body(error(404, 1005, "The customer with id 'x' does not exists.")));
        assertThatThrownBy(() -> adaptador.buscarTarjeta(CLIENTE_OPENPAY, "nada"))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(LISTA_DE_TARJETAS)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThatThrownBy(() -> adaptador.buscarTarjeta(CLIENTE_OPENPAY, "nada"))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(LISTA_DE_TARJETAS))
                .andRespond(withSuccess("{\"id\":\"k9x2abc\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adaptador.buscarTarjeta(CLIENTE_OPENPAY, "k9x2abc"))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- Registro ----

    @Test
    @DisplayName("el registro no contiene la tarjeta, la sesión del dispositivo, la llave ni el cuerpo, ni en los errores")
    void elRegistroNoFiltraDatos() {
        responderError(HttpStatus.PAYMENT_REQUIRED, 3003);
        cobrar();
        servidor.reset();
        servidor.expect(requestTo(COBROS)).andRespond(request -> {
            throw new IOException("Read timed out");
        });
        cobrar();
        servidor.reset();
        responderError(HttpStatus.BAD_REQUEST, 1001);
        assertThatThrownBy(this::cobrar).isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(registro.list).isNotEmpty().allSatisfy(evento -> {
            String texto = evento.getFormattedMessage();
            assertThat(texto).doesNotContain(TARJETA).doesNotContain(SESION).doesNotContain(LLAVE)
                    .doesNotContain("device_session_id").doesNotContain("source_id");
        });
    }
}
