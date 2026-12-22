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
import java.time.Instant;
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
    private static final String PAGINAS = BASE + "/v1/mprueba/checkouts";
    private static final String COBROS = BASE + "/v1/mprueba/charges";
    private static final IntentoPagoId REFERENCIA = new IntentoPagoId(UUID.fromString("11111111-2222-3333-4444-555555555555"));

    private static final String CONSULTA = COBROS + "?order_id=11111111-2222-3333-4444-555555555555&limit=20";
    /** Momento de creación del intento en las pruebas: 15:04:30 en Bogotá (UTC-5). */
    private static final Instant CREACION = Instant.parse("2026-12-21T20:04:30Z");
    /** La página cierra una hora después; con los segundos truncados. */
    private static final Instant CIERRE_PAGINA = CREACION.plus(Duration.ofMinutes(60));

    private MockRestServiceServer servidor;
    private OpenpayPasarelaAdapter adaptador;
    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();
    private final Logger loggerDelAdaptador = (Logger) LoggerFactory.getLogger(OpenpayPasarelaAdapter.class);

    private static OpenpayProperties propiedades(String merchantId, String llave, String urlBase) {
        return new OpenpayProperties(merchantId, llave, null, urlBase, "example.com", Duration.ofSeconds(5),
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
                new Pagador(new ClienteId("CLI-001"), nombre), "http://localhost:8080/creditos/pagos/" + REFERENCIA,
                CIERRE_PAGINA);
    }

    private static String respuestaDePagina(String id, String enlace) {
        return "{\"id\":\"" + id + "\",\"amount\":936497.00,\"currency\":\"COP\",\"iva\":\"0\","
                + "\"status\":\"available\",\"checkout_link\":\"" + enlace + "\","
                + "\"creation_date\":\"2026-12-21T15:04:30.039-0500\"}";
    }

    /** Un cobro de la lista de Openpay, con los campos que usa el adaptador. */
    private static String cobro(String estado, String metodo, String mensajeDeError, String plazo) {
        return "{\"id\":\"c-" + estado + "\",\"status\":\"" + estado + "\",\"method\":\"" + metodo + "\""
                + (mensajeDeError == null ? "" : ",\"error_message\":\"" + mensajeDeError + "\"")
                + (plazo == null ? "" : ",\"due_date\":\"" + plazo + "\"") + "}";
    }

    private static String lista(String... cobros) {
        return "[" + String.join(",", cobros) + "]";
    }

    /** Prepara la respuesta de la consulta de cobros del intento de las pruebas. */
    private void respondeLaConsulta(String cuerpo) {
        servidor.expect(requestTo(CONSULTA))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }

    // ---- crearCobro (página de pago) ----

    @Test
    @DisplayName("crearCobro: POST a /v1/{merchant}/checkouts con Basic auth de la llave privada y cuerpo JSON completo")
    void creaLaPaginaDePago() {
        String basic = "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8));
        servidor.expect(requestTo(PAGINAS))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", basic))
                .andExpect(header("Content-Type", containsString(MediaType.APPLICATION_JSON_VALUE)))
                // 936496.68 se redondea hacia arriba a 936497, como número JSON entero (no texto).
                .andExpect(jsonPath("$.amount").value(936497))
                .andExpect(content().string(containsString("\"amount\":936497,")))
                .andExpect(jsonPath("$.currency").value("COP"))
                .andExpect(jsonPath("$.iva").value("0"))
                .andExpect(jsonPath("$.description").value("CrediYa - cuota 1"))
                .andExpect(jsonPath("$.order_id").value(REFERENCIA.toString()))
                .andExpect(jsonPath("$.redirect_url").value("http://localhost:8080/creditos/pagos/" + REFERENCIA))
                .andExpect(jsonPath("$.customer.name").value("Ana"))
                .andExpect(jsonPath("$.customer.last_name").value("Pérez"))
                .andExpect(jsonPath("$.customer.email").value("cli-001@example.com"))
                .andExpect(jsonPath("$.customer.phone_number").doesNotExist())
                // 20:04:30Z + 60 min = 16:04:30 en Bogotá: el formato de la página trunca los segundos.
                .andExpect(jsonPath("$.expiration_date").value("2026-12-21 16:04"))
                // Openpay rechaza due_date en los checkouts (HTTP 400, error 1001): el plazo para pagar en efectivo es
                // el expiration_date, así que el cuerpo no debe llevarlo.
                .andExpect(jsonPath("$.due_date").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("due_date"))))
                .andExpect(jsonPath("$.send_email").value("false"))
                // La página de pago no lleva campos del cobro con tarjeta.
                .andExpect(jsonPath("$.method").doesNotExist())
                .andExpect(jsonPath("$.confirm").doesNotExist())
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://sandbox-api.openpay.co/ck/Ps1iH8UE"),
                        MediaType.APPLICATION_JSON));

        CobroCreado pagina = adaptador.crearCobro(solicitud("CrediYa - cuota 1", "Ana Pérez"));

        assertThat(pagina.transaccionId()).isEqualTo("ck1");
        assertThat(pagina.urlPago()).isEqualTo("https://sandbox-api.openpay.co/ck/Ps1iH8UE");
        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: el plazo sale en hora de Colombia aunque se calcule en UTC, sin fracciones de segundo y sin due_date")
    void plazoEnHoraDeColombia() {
        // 03:30:59.987 UTC del 22 es 22:30:59 del 21 en Bogotá: cambia el día respecto de UTC.
        Instant cierra = Instant.parse("2026-12-22T03:30:59.987Z");
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.expiration_date").value("2026-12-21 22:30"))
                .andExpect(jsonPath("$.due_date").doesNotExist())
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(new SolicitudCobro(REFERENCIA, Dinero.pesos(1), "d",
                new Pagador(new ClienteId("CLI-001"), "Ana"), "http://localhost:8080/r", cierra));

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
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.amount").value(Integer.parseInt(esperado)))
                // El JSON crudo lleva el entero seguido de coma: sin punto decimal ni notación científica.
                .andExpect(content().string(containsString("\"amount\":" + esperado + ",")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("E+"))))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(new SolicitudCobro(REFERENCIA, new Dinero(new BigDecimal(valor)), "d",
                new Pagador(new ClienteId("CLI-001"), "Ana"), "http://localhost:8080/r", CIERRE_PAGINA));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: recorta la descripción a 250 y el nombre y el apellido a 100 caracteres cada uno")
    void recortaDescripcionYNombre() {
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.description").value("d".repeat(250)))
                .andExpect(jsonPath("$.customer.name").value("n".repeat(100)))
                .andExpect(jsonPath("$.customer.last_name").value("a".repeat(100)))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d".repeat(400), "n".repeat(300) + " " + "a".repeat(300)));

        servidor.verify();
    }

    @ParameterizedTest(name = "nombre [{0}] -> {1} / {2}")
    @CsvSource(delimiter = '|', value = {
            "Ana|Ana|CrediYa",
            "Ana Pérez|Ana|Pérez",
            "  Ana   María  Pérez Gómez  |Ana|María Pérez Gómez",
            "Ana\tPérez|Ana|Pérez"})
    @DisplayName("crearCobro: el nombre se separa en la primera palabra y el resto; con una sola palabra el apellido es CrediYa")
    void nombreYApellido(String nombre, String esperadoNombre, String esperadoApellido) {
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.customer.name").value(esperadoNombre))
                .andExpect(jsonPath("$.customer.last_name").value(esperadoApellido))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d", nombre));

        servidor.verify();
    }

    @ParameterizedTest(name = "nombre [{0}] -> Cliente CrediYa")
    @CsvSource(value = {"''", "'   '"})
    @DisplayName("crearCobro: un nombre vacío o en blanco se reemplaza por 'Cliente' y 'CrediYa'")
    void nombreGenerico(String nombre) {
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.customer.name").value("Cliente"))
                .andExpect(jsonPath("$.customer.last_name").value("CrediYa"))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d", nombre));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: un nombre nulo también usa el nombre genérico")
    void nombreNulo() {
        servidor.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.customer.name").value("Cliente"))
                .andExpect(jsonPath("$.customer.last_name").value("CrediYa"))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptador.crearCobro(solicitud("d", null));

        servidor.verify();
    }

    @Test
    @DisplayName("crearCobro: el correo usa el identificador en minúsculas, sin caracteres inválidos, y el dominio configurado")
    void correoDelCliente() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer otro = MockRestServiceServer.bindTo(constructor).build();
        var propiedades = new OpenpayProperties("mprueba", LLAVE, null, BASE, "demo.crediya.test", Duration.ofSeconds(5),
                Duration.ofSeconds(20));
        var adaptadorConDominio = new OpenpayPasarelaAdapter(propiedades, constructor);
        otro.expect(requestTo(PAGINAS))
                .andExpect(jsonPath("$.customer.email").value("cli-a_1-x@demo.crediya.test"))
                .andRespond(withSuccess(respuestaDePagina("ck1", "https://ck"), MediaType.APPLICATION_JSON));

        adaptadorConDominio.crearCobro(new SolicitudCobro(REFERENCIA, Dinero.pesos(1), "d",
                new Pagador(new ClienteId("CLI-A_1 X"), "Ana"), "http://localhost:8080/r", CIERRE_PAGINA));

        otro.verify();
    }

    @Test
    @DisplayName("crearCobro: un 400 con el objeto de error de Openpay lanza PasarelaNoDisponibleException y registra el error sin llaves")
    void errorDeOpenpay() {
        servidor.expect(requestTo(PAGINAS)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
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
        servidor.expect(requestTo(PAGINAS)).andRespond(withServerError().contentType(MediaType.TEXT_HTML)
                .body("<html>Bad gateway</html>"));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getFormattedMessage()).contains("500"));
    }

    @Test
    @DisplayName("crearCobro: una respuesta sin enlace de pago lanza PasarelaNoDisponibleException y registra un WARN")
    void sinEnlaceDePago() {
        servidor.expect(requestTo(PAGINAS)).andRespond(withSuccess(
                "{\"id\":\"ck1\",\"status\":\"available\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getLevel()).isEqualTo(Level.WARN));
    }

    @Test
    @DisplayName("crearCobro: una respuesta sin identificador lanza PasarelaNoDisponibleException y registra un WARN")
    void sinIdentificador() {
        servidor.expect(requestTo(PAGINAS)).andRespond(withSuccess(
                "{\"checkout_link\":\"https://ck\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getLevel()).isEqualTo(Level.WARN));
    }

    @Test
    @DisplayName("crearCobro: un cuerpo vacío o que no es JSON lanza PasarelaNoDisponibleException")
    void cuerpoInvalido() {
        servidor.expect(requestTo(PAGINAS)).andRespond(withSuccess("no es json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("crearCobro: un fallo de red lanza PasarelaNoDisponibleException y conserva la causa")
    void falloDeRed() {
        servidor.expect(requestTo(PAGINAS)).andRespond(request -> {
            throw new IOException("conexión rechazada");
        });

        assertThatThrownBy(() -> adaptador.crearCobro(solicitud("d", "Ana")))
                .isInstanceOf(PasarelaNoDisponibleException.class)
                .hasMessage(PasarelaNoDisponibleException.MENSAJE)
                .hasCauseInstanceOf(org.springframework.web.client.ResourceAccessException.class);
    }

    // ---- consultarCobro (cobros del intento por order_id) ----

    @Test
    @DisplayName("consultarCobro: GET a /charges?order_id=<intento>&limit=20 con Basic auth de la llave privada")
    void consultaPorOrderId() {
        servidor.expect(requestTo(CONSULTA))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header("Authorization",
                        "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8))))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        adaptador.consultarCobro(REFERENCIA);

        servidor.verify();
    }

    @Test
    @DisplayName("consultarCobro: una lista vacía (el cliente aún no pagó) es PENDIENTE sin motivo")
    void listaVacia() {
        respondeLaConsulta("[]");

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.PENDIENTE);
        assertThat(resultado.motivo()).isNull();
        assertThat(resultado.plazoEfectivo()).isNull();
    }

    @Test
    @DisplayName("consultarCobro: un cobro completado es APROBADO, aunque haya otros fallidos o en curso")
    void completadoGana() {
        respondeLaConsulta(lista(
                cobro("in_progress", "store", null, "2026-12-22T15:04:30-05:00"),
                cobro("failed", "card", "Tarjeta rechazada", null),
                cobro("completed", "card", null, null),
                cobro("refunded", "card", null, null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.APROBADO);
        assertThat(resultado.motivo()).isNull();
        assertThat(registro.list).anySatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.INFO);
            assertThat(evento.getFormattedMessage()).contains("c-completed");
        });
    }

    @ParameterizedTest(name = "{0} -> RECHAZADO (revertido)")
    @CsvSource({"refunded", "chargeback_accepted"})
    @DisplayName("consultarCobro: un cobro revertido es RECHAZADO con el motivo de reversión")
    void revertido(String estadoOpenpay) {
        respondeLaConsulta(lista(cobro("failed", "card", "x", null), cobro(estadoOpenpay, "card", null, null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.RECHAZADO);
        assertThat(resultado.motivo()).isEqualTo("El cobro fue revertido por la pasarela");
    }

    @Test
    @DisplayName("consultarCobro: lo revertido gana a lo que está en curso")
    void revertidoGanaAEnCurso() {
        respondeLaConsulta(lista(cobro("in_progress", "bank_account", null, null), cobro("refunded", "card", null, null)));

        assertThat(adaptador.consultarCobro(REFERENCIA).estado()).isEqualTo(EstadoCobro.RECHAZADO);
    }

    @ParameterizedTest(name = "{0} con tarjeta o PSE -> EN_PROCESO sin plazo")
    @CsvSource({"in_progress, card", "charge_pending, bank_account", "in_progress, bank_account",
            "chargeback_pending, card"})
    @DisplayName("consultarCobro: un cobro en curso que no es en tienda es EN_PROCESO, sin plazo de pago en efectivo")
    void enProcesoSinTienda(String estadoOpenpay, String metodo) {
        respondeLaConsulta(lista(cobro(estadoOpenpay, metodo, null, "2026-12-22T15:04:30-05:00")));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(resultado.motivo()).isNull();
        assertThat(resultado.plazoEfectivo()).isNull();
    }

    @Test
    @DisplayName("consultarCobro: un cobro en tienda en curso es EN_PROCESO con su due_date como plazo")
    void enProcesoEnTienda() {
        respondeLaConsulta(lista(cobro("in_progress", "store", null, "2018-05-28T13:45:00-05:00")));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(resultado.plazoEfectivo()).isEqualTo(Instant.parse("2018-05-28T18:45:00Z"));
    }

    @Test
    @DisplayName("consultarCobro: el due_date con el desfase sin dos puntos (-0500) también se interpreta")
    void plazoConDesfaseSinDosPuntos() {
        respondeLaConsulta(lista(cobro("in_progress", "store", null, "2018-05-28T13:45:00.000-0500")));

        assertThat(adaptador.consultarCobro(REFERENCIA).plazoEfectivo()).isEqualTo(Instant.parse("2018-05-28T18:45:00Z"));
    }

    @Test
    @DisplayName("consultarCobro: un due_date que no se entiende queda en nulo y se registra un WARN")
    void plazoInvalido() {
        respondeLaConsulta(lista(cobro("in_progress", "store", null, "mañana por la tarde")));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(resultado.plazoEfectivo()).isNull();
        assertThat(registro.list).anySatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("due_date");
        });
    }

    @Test
    @DisplayName("consultarCobro: un cobro en tienda sin due_date es EN_PROCESO con plazo nulo")
    void tiendaSinPlazo() {
        respondeLaConsulta(lista(cobro("in_progress", "store", null, null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(resultado.plazoEfectivo()).isNull();
    }

    @Test
    @DisplayName("consultarCobro: un estado desconocido es EN_PROCESO (no se asume que el pago falló) y se registra un WARN")
    void estadoDesconocido() {
        respondeLaConsulta(lista(cobro("estado_nuevo", "card", null, null)));

        assertThat(adaptador.consultarCobro(REFERENCIA).estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(registro.list).anySatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("estado_nuevo");
        });
    }

    @Test
    @DisplayName("consultarCobro: solo cobros fallidos o cancelados es PENDIENTE (la página sigue abierta) con el mensaje del más reciente")
    void soloFallidos() {
        // Openpay devuelve del más nuevo al más viejo.
        respondeLaConsulta(lista(
                cobro("failed", "card", "Fondos insuficientes", null),
                cobro("cancelled", "store", "Cancelado por falta de pago", null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.PENDIENTE);
        assertThat(resultado.motivo()).isEqualTo("Fondos insuficientes");
    }

    @Test
    @DisplayName("consultarCobro: un fallo sin error_message usa el motivo genérico")
    void fallidoSinMensaje() {
        respondeLaConsulta(lista(cobro("failed", "card", null, null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.PENDIENTE);
        assertThat(resultado.motivo()).isEqualTo("El cobro no se pudo completar");
    }

    @Test
    @DisplayName("consultarCobro: un cobro en curso gana a los fallidos: no hay motivo de fallo que mostrar")
    void enCursoGanaAFallidos() {
        respondeLaConsulta(lista(cobro("failed", "card", "Rechazada", null), cobro("in_progress", "bank_account", null, null)));

        ResultadoCobro resultado = adaptador.consultarCobro(REFERENCIA);

        assertThat(resultado.estado()).isEqualTo(EstadoCobro.EN_PROCESO);
        assertThat(resultado.motivo()).isNull();
    }

    @Test
    @DisplayName("consultarCobro: un cuerpo que no es una lista lanza PasarelaNoDisponibleException y registra un WARN")
    void cuerpoQueNoEsLista() {
        respondeLaConsulta("{\"id\":\"trx1\",\"status\":\"completed\"}");

        assertThatThrownBy(() -> adaptador.consultarCobro(REFERENCIA))
                .isInstanceOf(PasarelaNoDisponibleException.class);
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getLevel()).isEqualTo(Level.WARN));
    }

    @Test
    @DisplayName("consultarCobro: un cuerpo vacío o que no es JSON lanza PasarelaNoDisponibleException")
    void consultaConCuerpoInvalido() {
        respondeLaConsulta("no es json");

        assertThatThrownBy(() -> adaptador.consultarCobro(REFERENCIA))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("consultarCobro: un 404 o un 500 lanzan PasarelaNoDisponibleException")
    void errorHttpEnLaConsulta() {
        servidor.expect(requestTo(CONSULTA)).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> adaptador.consultarCobro(REFERENCIA)).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("consultarCobro: un fallo de red lanza PasarelaNoDisponibleException")
    void consultaConFalloDeRed() {
        servidor.expect(requestTo(CONSULTA)).andRespond(request -> {
            throw new IOException("tiempo agotado");
        });

        assertThatThrownBy(() -> adaptador.consultarCobro(REFERENCIA)).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- cerrarPagina ----

    private static final String PAGINA = PAGINAS + "/chk1";
    private static final String CIERRE = PAGINA + "?status=expired";

    private static String paginaConEstado(String estado) {
        return "{\"id\":\"chk1\",\"status\":\"" + estado + "\"}";
    }

    /** Prepara la respuesta al PUT que cierra la página. */
    private void respondeAlCierre(org.springframework.test.web.client.ResponseCreator respuesta) {
        servidor.expect(requestTo(CIERRE))
                .andExpect(method(org.springframework.http.HttpMethod.PUT))
                .andRespond(respuesta);
    }

    @Test
    @DisplayName("cerrarPagina: PUT ?status=expired con cuerpo {} y Basic auth; si queda expired devuelve true")
    void cierraLaPagina() {
        String basic = "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8));
        servidor.expect(requestTo(CIERRE))
                .andExpect(method(org.springframework.http.HttpMethod.PUT))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .queryParam("status", "expired"))
                .andExpect(header("Authorization", basic))
                .andExpect(header("Content-Type", containsString(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(content().string("{}"))
                .andRespond(withSuccess(paginaConEstado("expired"), MediaType.APPLICATION_JSON));

        assertThat(adaptador.cerrarPagina("chk1")).isTrue();
        servidor.verify();
    }

    @Test
    @DisplayName("cerrarPagina: un 200 con otro estado devuelve false")
    void cierreSinEfecto() {
        respondeAlCierre(withSuccess(paginaConEstado("available"), MediaType.APPLICATION_JSON));

        assertThat(adaptador.cerrarPagina("chk1")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"expired,true", "cancelled,true", "completed,false", "available,false"})
    @DisplayName("cerrarPagina: ante un 400 consulta la página; solo expired o cancelled cuentan como cerrada")
    void cierreRechazado(String estado, boolean cerrada) {
        respondeAlCierre(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error_code\":1001,\"description\":\"Checkout already expired.\"}"));
        servidor.expect(requestTo(PAGINA))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andRespond(withSuccess(paginaConEstado(estado), MediaType.APPLICATION_JSON));

        assertThat(adaptador.cerrarPagina("chk1")).isEqualTo(cerrada);
        servidor.verify();
    }

    @Test
    @DisplayName("cerrarPagina: un 404 (no es una página) devuelve false sin más llamadas")
    void cierreDeUnaPaginaDesconocida() {
        respondeAlCierre(withResourceNotFound());

        assertThat(adaptador.cerrarPagina("chk1")).isFalse();
        servidor.verify();
    }

    @ParameterizedTest
    @CsvSource({"500", "401"})
    @DisplayName("cerrarPagina: un 500 o un 401 lanzan PasarelaNoDisponibleException")
    void errorAlCerrar(int estado) {
        respondeAlCierre(org.springframework.test.web.client.response.MockRestResponseCreators
                .withStatus(org.springframework.http.HttpStatus.valueOf(estado)));

        assertThatThrownBy(() -> adaptador.cerrarPagina("chk1")).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("cerrarPagina: un cuerpo que no es JSON lanza PasarelaNoDisponibleException")
    void cierreConCuerpoInvalido() {
        respondeAlCierre(withSuccess("no es json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.cerrarPagina("chk1")).isInstanceOf(PasarelaNoDisponibleException.class);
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
