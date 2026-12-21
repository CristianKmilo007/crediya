package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.CobroCreado;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.Pagador;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.SolicitudCobro;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPagoId;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Pruebas del adaptador de Openpay sin red: un {@link MockRestServiceServer} reemplaza a la API real, de modo que
 * ninguna prueba llama a Openpay ni usa las llaves reales del desarrollador (aquí solo hay llaves falsas).
 */
class OpenpayPasarelaAdapterTest {

    private static final String LLAVE = "sk_prueba";
    private static final String BASE = "https://sandbox-api.openpay.co";
    private static final String COBROS = BASE + "/v1/mprueba/charges";
    private static final IntentoPagoId REFERENCIA = new IntentoPagoId(UUID.fromString("11111111-2222-3333-4444-555555555555"));

    private MockRestServiceServer servidor;
    private OpenpayPasarelaAdapter adaptador;
    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();
    private final Logger loggerDelAdaptador = (Logger) LoggerFactory.getLogger(OpenpayPasarelaAdapter.class);

    private static OpenpayProperties propiedades(String merchantId, String llave, String urlBase) {
        return new OpenpayProperties(merchantId, llave, urlBase, "example.com", Duration.ofSeconds(5),
                Duration.ofSeconds(20));
    }

    @BeforeEach
    void preparar() {
        RestClient.Builder constructor = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(constructor).build();
        adaptador = new OpenpayPasarelaAdapter(propiedades("mprueba", LLAVE, BASE), constructor);
        registro.start();
        loggerDelAdaptador.addAppender(registro);
    }

    @AfterEach
    void limpiar() {
        loggerDelAdaptador.detachAppender(registro);
    }

    private static SolicitudCobro solicitud(String descripcion, String nombre) {
        return new SolicitudCobro(REFERENCIA, new Dinero(new BigDecimal("936496.68")), descripcion,
                new Pagador(new ClienteId("CLI-001"), nombre), "http://localhost:8080/creditos/pagos/" + REFERENCIA);
    }

    private static String respuestaDeCobro(String id, String url) {
        return "{\"id\":\"" + id + "\",\"status\":\"charge_pending\",\"payment_method\":{\"type\":\"redirect\","
                + "\"url\":\"" + url + "\"}}";
    }

    private static String respuestaDeEstado(String estado, String mensajeDeError) {
        return "{\"id\":\"trx1\",\"status\":\"" + estado + "\""
                + (mensajeDeError == null ? "" : ",\"error_message\":\"" + mensajeDeError + "\"") + "}";
    }

    // ---- crearCobro ----

    @Test
    @DisplayName("crearCobro: POST a /v1/{merchant}/charges con Basic auth de la llave privada y cuerpo JSON completo")
    void creaElCobro() {
        String basic = "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8));
        servidor.expect(requestTo(COBROS))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", basic))
                .andExpect(header("Content-Type", containsString(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(jsonPath("$.method").value("card"))
                // 936496.68 se redondea hacia arriba a 936497, como número JSON entero (no texto).
                .andExpect(jsonPath("$.amount").value(936497))
                .andExpect(content().string(containsString("\"amount\":936497,")))
                .andExpect(jsonPath("$.currency").value("COP"))
                .andExpect(jsonPath("$.iva").value("0"))
                .andExpect(jsonPath("$.description").value("CrediYa - cuota 1"))
                .andExpect(jsonPath("$.order_id").value(REFERENCIA.toString()))
                .andExpect(jsonPath("$.customer.name").value("Ana Pérez"))
                .andExpect(jsonPath("$.customer.email").value("cli-001@example.com"))
                .andExpect(jsonPath("$.confirm").value(false))
                .andExpect(jsonPath("$.send_email").value(false))
                .andExpect(jsonPath("$.redirect_url").value("http://localhost:8080/creditos/pagos/" + REFERENCIA))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://sandbox-api.openpay.co/pay/trx1"),
                        MediaType.APPLICATION_JSON));

        CobroCreado cobro = adaptador.crearCobro(solicitud("CrediYa - cuota 1", "Ana Pérez"));

        assertThat(cobro.transaccionId()).isEqualTo("trx1");
        assertThat(cobro.urlPago()).isEqualTo("https://sandbox-api.openpay.co/pay/trx1");
        servidor.verify();
    }

    @Test
    @DisplayName("el nombre de la pasarela es openpay")
    void nombre() {
        assertThat(adaptador.nombre()).isEqualTo("openpay");
    }

    @ParameterizedTest(name = "{0} COP -> amount {1}")
    @CsvSource({
            "519348.94, 519349",
            "100000.00, 100000",
            "0.01, 1",
            "936496.68, 936497",
            "250000.50, 250001"})
    @DisplayName("crearCobro: el monto sale en pesos enteros redondeados hacia arriba, como entero JSON sin punto decimal")
    void montoEnPesosEnteros(String valor, String esperado) {
        servidor.expect(requestTo(COBROS))
                .andExpect(jsonPath("$.amount").value(Integer.parseInt(esperado)))
                // El JSON crudo lleva el entero seguido de coma: sin punto decimal ni notación científica.
                .andExpect(content().string(containsString("\"amount\":" + esperado + ",")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("E+"))))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://pay"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(new SolicitudCobro(REFERENCIA, new Dinero(new BigDecimal(valor)), "d",
                new Pagador(new ClienteId("CLI-001"), "Ana"), "http://localhost:8080/r"));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: recorta la descripción a 250 y el nombre a 100 caracteres")
    void recortaDescripcionYNombre() {
        servidor.expect(requestTo(COBROS))
                .andExpect(jsonPath("$.description").value("d".repeat(250)))
                .andExpect(jsonPath("$.customer.name").value("n".repeat(100)))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://pay"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d".repeat(400), "n".repeat(300)));

        servidor.verify();
    }

    @ParameterizedTest(name = "nombre [{0}] -> Cliente CrediYa")
    @CsvSource(value = {"''", "'   '"})
    @DisplayName("crearCobro: un nombre vacío o en blanco se reemplaza por 'Cliente CrediYa'")
    void nombreGenerico(String nombre) {
        servidor.expect(requestTo(COBROS))
                .andExpect(jsonPath("$.customer.name").value("Cliente CrediYa"))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://pay"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d", nombre));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: un nombre nulo también usa el nombre genérico")
    void nombreNulo() {
        servidor.expect(requestTo(COBROS))
                .andExpect(jsonPath("$.customer.name").value("Cliente CrediYa"))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://pay"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d", null));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: el correo usa el identificador en minúsculas, sin caracteres inválidos, y el dominio configurado")
    void correoDelCliente() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer otro = MockRestServiceServer.bindTo(constructor).build();
        var propiedades = new OpenpayProperties("mprueba", LLAVE, BASE, "demo.crediya.test", Duration.ofSeconds(5),
                Duration.ofSeconds(20));
        var adaptadorConDominio = new OpenpayPasarelaAdapter(propiedades, constructor);
        otro.expect(requestTo(COBROS))
                .andExpect(jsonPath("$.customer.email").value("cli-a_1-x@demo.crediya.test"))
                .andRespond(withSuccess(respuestaDeCobro("trx1", "https://pay"), MediaType.APPLICATION_JSON));

        adaptadorConDominio.crearCobro(new SolicitudCobro(REFERENCIA, Dinero.pesos(1), "d",
                new Pagador(new ClienteId("CLI-A_1 X"), "Ana"), "http://localhost:8080/r"));

        otro.verify();
    }

    @Test
    @DisplayName("crearCobro: un 400 con el objeto de error de Openpay lanza PasarelaNoDisponibleException y registra el error sin llaves")
    void errorDeOpenpay() {
        servidor.expect(requestTo(COBROS)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"category\":\"request\",\"description\":\"amount must be valid\",\"http_code\":400,"
                        + "\"error_code\":1001,\"request_id\":\"req-123\"}"));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class)
                .hasMessage(PasarelaNoDisponibleException.MENSAJE)
                .extracting(e -> ((PasarelaNoDisponibleException) e).codigo())
                .isEqualTo(CodigoError.PASARELA_NO_DISPONIBLE);

        assertThat(registro.list).anySatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("400", "amount must be valid", "req-123");
        });
        assertThat(registro.list).noneSatisfy(evento -> assertThat(evento.getFormattedMessage()).contains(LLAVE));
    }

    @Test
    @DisplayName("crearCobro: un 500 lanza PasarelaNoDisponibleException aunque el cuerpo no sea JSON")
    void errorDelServidor() {
        servidor.expect(requestTo(COBROS)).andRespond(withServerError().contentType(MediaType.TEXT_HTML)
                .body("<html>Bad gateway</html>"));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getFormattedMessage()).contains("500"));
    }

    @Test
    @DisplayName("crearCobro: una respuesta sin URL de pago lanza PasarelaNoDisponibleException")
    void sinUrlDePago() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess(
                "{\"id\":\"trx1\",\"status\":\"charge_pending\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("crearCobro: una respuesta sin identificador lanza PasarelaNoDisponibleException")
    void sinIdentificador() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess(
                "{\"payment_method\":{\"url\":\"https://pay\"}}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("crearCobro: un cuerpo vacío o que no es JSON lanza PasarelaNoDisponibleException")
    void cuerpoInvalido() {
        servidor.expect(requestTo(COBROS)).andRespond(withSuccess("no es json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("crearCobro: un fallo de red lanza PasarelaNoDisponibleException y conserva la causa")
    void falloDeRed() {
        servidor.expect(requestTo(COBROS)).andRespond(request -> {
            throw new IOException("conexión rechazada");
        });

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class)
                .hasMessage(PasarelaNoDisponibleException.MENSAJE)
                .hasCauseInstanceOf(org.springframework.web.client.ResourceAccessException.class);
    }

    // ---- consultarCobro ----

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "completed, APROBADO",
            "charge_pending, PENDIENTE",
            "in_progress, PENDIENTE",
            "chargeback_pending, PENDIENTE",
            "refunded, RECHAZADO",
            "chargeback_accepted, RECHAZADO",
            "failed, RECHAZADO",
            "cancelled, RECHAZADO",
            "estado_nuevo, PENDIENTE"})
    @DisplayName("consultarCobro: traduce cada estado de Openpay")
    void traduceElEstado(String estadoOpenpay, EstadoCobro esperado) {
        servidor.expect(requestTo(COBROS + "/trx1"))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header("Authorization",
                        "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8))))
                .andRespond(withSuccess(respuestaDeEstado(estadoOpenpay, null), MediaType.APPLICATION_JSON));

        ResultadoCobro resultado = adaptador.consultarCobro("trx1");

        assertThat(resultado.estado()).isEqualTo(esperado);
        if (esperado == EstadoCobro.RECHAZADO) {
            assertThat(resultado.motivo()).isNotBlank();
        } else {
            assertThat(resultado.motivo()).isNull();
        }
        servidor.verify();
    }

    @Test
    @DisplayName("consultarCobro: un estado desconocido es PENDIENTE y se registra un WARN")
    void estadoDesconocido() {
        servidor.expect(requestTo(COBROS + "/trx1")).andRespond(
                withSuccess(respuestaDeEstado("estado_nuevo", null), MediaType.APPLICATION_JSON));

        assertThat(adaptador.consultarCobro("trx1").estado()).isEqualTo(EstadoCobro.PENDIENTE);
        assertThat(registro.list).anySatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("estado_nuevo");
        });
    }

    @Test
    @DisplayName("consultarCobro: un cobro fallido trae el error_message de Openpay como motivo")
    void motivoDelRechazo() {
        servidor.expect(requestTo(COBROS + "/trx1")).andRespond(withSuccess(
                respuestaDeEstado("failed", "La tarjeta fue rechazada"), MediaType.APPLICATION_JSON));

        ResultadoCobro resultado = adaptador.consultarCobro("trx1");

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.RECHAZADO);
        assertThat(resultado.motivo()).isEqualTo("La tarjeta fue rechazada");
    }

    @Test
    @DisplayName("consultarCobro: el identificador viaja como variable de la plantilla, no concatenado a la ruta")
    void identificadorComoVariable() {
        servidor.expect(requestTo(BASE + "/v1/mprueba/charges/a%2Fb%3Fc"))
                .andRespond(withSuccess(respuestaDeEstado("completed", null), MediaType.APPLICATION_JSON));

        assertThat(adaptador.consultarCobro("a/b?c").estado()).isEqualTo(EstadoCobro.APROBADO);
        servidor.verify();
    }

    @Test
    @DisplayName("consultarCobro: un 404 lanza PasarelaNoDisponibleException")
    void cobroInexistente() {
        servidor.expect(requestTo(COBROS + "/trx1")).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> adaptador.consultarCobro("trx1")).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("consultarCobro: un fallo de red lanza PasarelaNoDisponibleException")
    void consultaConFalloDeRed() {
        servidor.expect(requestTo(COBROS + "/trx1")).andRespond(request -> {
            throw new IOException("tiempo agotado");
        });

        assertThatThrownBy(() -> adaptador.consultarCobro("trx1")).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- Validación al arrancar ----

    @Test
    @DisplayName("arranque: falta el merchantId")
    void sinMerchantId() {
        for (String vacio : new String[] {null, "", "  "}) {
            assertThatThrownBy(() -> new OpenpayPasarelaAdapter(propiedades(vacio, LLAVE, BASE), RestClient.builder()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("OPENPAY_MERCHANT_ID");
        }
    }

    @Test
    @DisplayName("arranque: falta la llave privada")
    void sinLlavePrivada() {
        for (String vacia : new String[] {null, "", "  "}) {
            assertThatThrownBy(() -> new OpenpayPasarelaAdapter(propiedades("mprueba", vacia, BASE),
                    RestClient.builder()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("OPENPAY_PRIVATE_KEY");
        }
    }

    @Test
    @DisplayName("arranque: una llave que no empieza por sk_ se rechaza sin mostrar su valor y avisa de la llave pública")
    void llaveNoPrivada() {
        assertThatThrownBy(() -> new OpenpayPasarelaAdapter(propiedades("mprueba", "pk_publica_secreta", BASE),
                RestClient.builder()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sk_")
                .hasMessageContaining("pk_")
                .hasMessageNotContaining("pk_publica_secreta");
    }

    @Test
    @DisplayName("arranque: la URL base debe ser HTTPS")
    void urlBaseSinHttps() {
        assertThatThrownBy(() -> new OpenpayPasarelaAdapter(
                propiedades("mprueba", LLAVE, "http://sandbox-api.openpay.co"), RestClient.builder()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https://");
    }

    @Test
    @DisplayName("el constructor de producción (con tiempos de conexión y lectura) arranca con una configuración válida")
    void constructorDeProduccion() {
        assertThat(new OpenpayPasarelaAdapter(propiedades("mprueba", LLAVE, BASE)).nombre()).isEqualTo("openpay");
    }

    @Test
    @DisplayName("toString de las propiedades oculta la llave privada")
    void toStringOcultaLaLlave() {
        String texto = propiedades("mprueba", "sk_muy_secreta", BASE).toString();

        assertThat(texto).doesNotContain("sk_muy_secreta").contains("mprueba", "<oculta>");
        assertThat(propiedades("mprueba", "", BASE).toString()).contains("<vacía>");
    }
}
