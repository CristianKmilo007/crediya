package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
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
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.Tarjeta;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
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
 * Pruebas del adaptador de tarjetas de Openpay sin red: un {@link MockRestServiceServer} reemplaza a la API real, de modo
 * que ninguna prueba llama a Openpay ni usa llaves reales. Cubren cada petición (URL, autenticación y cuerpo), la lectura
 * tolerante de la tarjeta, la traducción de cada código de error y que ningún registro contenga tokens ni llaves.
 */
class OpenpayTarjetasAdapterTest {

    private static final String LLAVE = "sk_prueba";
    private static final String BASE = "https://sandbox-api.openpay.co";
    private static final String CLIENTES = BASE + "/v1/mprueba/customers";
    private static final String TARJETAS = CLIENTES + "/a3cenmdjsalnukqrulr4/cards";
    private static final String TOKEN = "kqh8tokensecreto";
    private static final String SESION = "sesion_secreta-123";
    private static final String CLIENTE_OPENPAY = "a3cenmdjsalnukqrulr4";
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    private MockRestServiceServer servidor;
    private OpenpayTarjetasAdapter adaptador;
    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(OpenpayTarjetasAdapter.class);
    /** El error HTTP de Openpay lo registra el método compartido del adaptador de pagos. */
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

    private static String error(int http, int codigo, String descripcion) {
        return "{\"category\":\"request\",\"description\":\"" + descripcion + "\",\"http_code\":" + http
                + ",\"error_code\":" + codigo + ",\"request_id\":\"req-9\"}";
    }

    private static final String TARJETA_JSON = "{\"id\":\"k9x2abc\",\"card_number\":\"411111XXXXXX1111\","
            + "\"holder_name\":\"ANA PEREZ\",\"expiration_month\":\"12\",\"expiration_year\":\"29\","
            + "\"brand\":\"VISA\",\"bank_name\":\"Banco de Prueba\",\"type\":\"CREDIT\","
            + "\"creation_date\":\"2026-12-21T10:00:00-05:00\"}";

    // ---- crearOBuscarCliente ----

    @Test
    @DisplayName("crearOBuscarCliente: POST /customers con Basic auth, nombre, apellido, correo sintético, requires_account=false y external_id")
    void creaElCliente() {
        String basic = "Basic " + Base64.getEncoder().encodeToString((LLAVE + ":").getBytes(StandardCharsets.UTF_8));
        servidor.expect(requestTo(CLIENTES))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", basic))
                .andExpect(jsonPath("$.name").value("Ana"))
                .andExpect(jsonPath("$.last_name").value("Pérez Gómez"))
                // El mismo correo sintético que usa la página de pago.
                .andExpect(jsonPath("$.email").value("cli-001@demo.crediya.test"))
                .andExpect(jsonPath("$.requires_account").value(false))
                .andExpect(jsonPath("$.external_id").value("CLI-001"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"" + CLIENTE_OPENPAY + "\",\"name\":\"Ana\",\"external_id\":\"CLI-001\"}"));

        assertThat(adaptador.crearOBuscarCliente(CLIENTE, "Ana Pérez Gómez")).isEqualTo(CLIENTE_OPENPAY);
        servidor.verify();
    }

    @Test
    @DisplayName("crearOBuscarCliente: sin nombre usa el nombre y el apellido genéricos, igual que la página de pago")
    void creaElClienteSinNombre() {
        servidor.expect(requestTo(CLIENTES))
                .andExpect(jsonPath("$.name").value("Cliente"))
                .andExpect(jsonPath("$.last_name").value("CrediYa"))
                .andRespond(withSuccess("{\"id\":\"c1\"}", MediaType.APPLICATION_JSON));

        assertThat(adaptador.crearOBuscarCliente(CLIENTE, null)).isEqualTo("c1");
    }

    @Test
    @DisplayName("crearOBuscarCliente: 409 con error 2003 busca al cliente con GET ?external_id= y usa el que coincide")
    void buscaSiYaExiste() {
        servidor.expect(requestTo(CLIENTES)).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .body(error(409, 2003, "The external_id already exists")));
        servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", containsString("Basic ")))
                .andRespond(withSuccess("[{\"id\":\"otro\",\"external_id\":\"CLI-002\"},"
                        + "{\"id\":\"" + CLIENTE_OPENPAY + "\",\"external_id\":\"CLI-001\"}]",
                        MediaType.APPLICATION_JSON));

        assertThat(adaptador.crearOBuscarCliente(CLIENTE, "Ana")).isEqualTo(CLIENTE_OPENPAY);
        servidor.verify();
    }

    @Test
    @DisplayName("crearOBuscarCliente: el external_id se codifica en la URL, nunca se pega como texto")
    void codificaElExternalId() {
        servidor.expect(requestTo(CLIENTES)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body(error(409, 2003, "ya existe")));
        servidor.expect(requestTo(CLIENTES + "?external_id=A%26B%3D1%20x"))
                .andRespond(withSuccess("[{\"id\":\"c9\",\"external_id\":\"A&B=1 x\"}]", MediaType.APPLICATION_JSON));

        assertThat(adaptador.crearOBuscarCliente(new ClienteId("A&B=1 x"), "Ana")).isEqualTo("c9");
        servidor.verify();
    }

    @Test
    @DisplayName("crearOBuscarCliente: si la búsqueda no devuelve a ese cliente (lista vacía o de otros) lanza PasarelaNoDisponibleException")
    void noTomaAOtroCliente() {
        servidor.expect(requestTo(CLIENTES)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body(error(409, 2003, "ya existe")));
        servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001"))
                .andRespond(withSuccess("[{\"id\":\"otro\",\"external_id\":\"CLI-002\"}]", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adaptador.crearOBuscarCliente(CLIENTE, "Ana"))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("crearOBuscarCliente: otro error (por ejemplo 422) o una respuesta sin id lanza PasarelaNoDisponibleException")
    void otrosErroresDelCliente() {
        servidor.expect(requestTo(CLIENTES)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_JSON).body(error(422, 1001, "mal")));
        assertThatThrownBy(() -> adaptador.crearOBuscarCliente(CLIENTE, "Ana"))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(CLIENTES)).andRespond(withSuccess("{\"name\":\"Ana\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adaptador.crearOBuscarCliente(CLIENTE, "Ana"))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- buscarCliente ----

    @Test
    @DisplayName("buscarCliente: GET ?external_id= sin crear nada; vacío si la respuesta no trae a ese cliente")
    void buscaSinCrear() {
        servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"id\":\"" + CLIENTE_OPENPAY + "\",\"external_id\":\"CLI-001\"}]",
                        MediaType.APPLICATION_JSON));
        assertThat(adaptador.buscarCliente(CLIENTE)).contains(CLIENTE_OPENPAY);

        for (String sinElCliente : List.of("[]", "[{\"id\":\"otro\",\"external_id\":\"CLI-002\"}]")) {
            servidor.reset();
            servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001"))
                    .andRespond(withSuccess(sinElCliente, MediaType.APPLICATION_JSON));
            assertThat(adaptador.buscarCliente(CLIENTE)).as(sinElCliente).isEmpty();
        }
    }

    @Test
    @DisplayName("buscarCliente: una respuesta que no es una lista, o un error, lanza PasarelaNoDisponibleException")
    void errorAlBuscarElCliente() {
        servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adaptador.buscarCliente(CLIENTE)).isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(CLIENTES + "?external_id=CLI-001"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> adaptador.buscarCliente(CLIENTE)).isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- guardarTarjeta ----

    @Test
    @DisplayName("guardarTarjeta: POST /customers/{id}/cards con token_id y device_session_id, y mapea la tarjeta")
    void guardaLaTarjeta() {
        servidor.expect(requestTo(TARJETAS))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", containsString("Basic ")))
                .andExpect(jsonPath("$.token_id").value(TOKEN))
                .andExpect(jsonPath("$.device_session_id").value(SESION))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("card_number"))))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(TARJETA_JSON));

        Tarjeta tarjeta = adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION);

        assertThat(tarjeta).isEqualTo(new Tarjeta("k9x2abc", "visa", "1111", "ANA PEREZ", "12", "29",
                "Banco de Prueba", "credit"));
        servidor.verify();
    }

    @ParameterizedTest(name = "guardarTarjeta: error {0} -> {1} {2}")
    @CsvSource({
            "409, 2002, TARJETA_YA_GUARDADA, Esta tarjeta ya está guardada.",
            "422, 2004, TARJETA_NUMERO_INVALIDO, El número de la tarjeta no es válido.",
            "422, 2007, TARJETA_NUMERO_INVALIDO, Esta tarjeta no se puede usar en este ambiente.",
            "422, 2005, TARJETA_VENCIDA, La tarjeta está vencida.",
            "422, 2006, TARJETA_CVV_INVALIDO, El código de seguridad de la tarjeta no es válido.",
            "422, 2009, TARJETA_CVV_INVALIDO, El código de seguridad de la tarjeta no es válido.",
            "402, 3001, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3002, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3003, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3004, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3005, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3009, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3010, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3011, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "402, 3012, TARJETA_RECHAZADA, El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.",
            "400, 1001, TARJETA_TOKEN_INVALIDO, No se pudo leer la tarjeta. Escríbala de nuevo e intente otra vez.",
            "422, 1003, TARJETA_TOKEN_INVALIDO, No se pudo leer la tarjeta. Escríbala de nuevo e intente otra vez.",
            "404, 1005, TARJETA_TOKEN_INVALIDO, No se pudo leer la tarjeta. Escríbala de nuevo e intente otra vez."})
    @DisplayName("guardarTarjeta: cada código de error de Openpay se traduce a su excepción, estado y mensaje en español")
    void traduceLosErrores(int http, int codigo, CodigoError esperado, String mensaje) {
        servidor.expect(requestTo(TARJETAS)).andRespond(withStatus(HttpStatus.valueOf(http))
                .contentType(MediaType.APPLICATION_JSON).body(error(http, codigo, "detalle del proveedor")));

        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOfSatisfying(CrediYaException.class, e -> {
                    assertThat(e.codigo()).isEqualTo(esperado);
                    assertThat(e.getMessage()).isEqualTo(mensaje);
                    // 409 para «ya guardada»; 422 para el resto (excepto la pasarela, que no pasa por aquí).
                    assertThat(e).isInstanceOf(esperado == CodigoError.TARJETA_YA_GUARDADA
                            ? ConflictoDeEstadoException.class : ReglaDeNegocioException.class);
                });
    }

    @Test
    @DisplayName("guardarTarjeta: un código desconocido, un 5xx, un cuerpo que no es JSON o una respuesta sin id es PasarelaNoDisponibleException")
    void erroresInesperadosAlGuardar() {
        servidor.expect(requestTo(TARJETAS)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_JSON).body(error(422, 9999, "algo nuevo")));
        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        // Un 5xx con el código de una tarjeta rechazada sigue siendo un fallo de la pasarela, no del cliente.
        servidor.expect(requestTo(TARJETAS)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON).body(error(500, 2004, "falla interna")));
        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(TARJETAS)).andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.TEXT_HTML).body("<html>proxy</html>"));
        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(TARJETAS)).andRespond(withSuccess("{\"brand\":\"visa\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("un fallo de red o de tiempo es PasarelaNoDisponibleException y conserva la causa")
    void falloDeRed() {
        servidor.expect(requestTo(TARJETAS)).andRespond(request -> {
            throw new IOException("tiempo agotado");
        });

        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class)
                .hasCauseInstanceOf(org.springframework.web.client.ResourceAccessException.class);
    }

    // ---- listarTarjetas ----

    @Test
    @DisplayName("listarTarjetas: GET /customers/{id}/cards?offset=0&limit=10; una lista vacía da una lista vacía")
    void listaVacia() {
        servidor.expect(requestTo(TARJETAS + "?offset=0&limit=10")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", containsString("Basic ")))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(adaptador.listarTarjetas(CLIENTE_OPENPAY)).isEmpty();
        servidor.verify();
    }

    @Test
    @DisplayName("listarTarjetas: lee con tolerancia; marca y tipo en minúsculas, terminación = últimos 4, campos ausentes o nulos quedan nulos")
    void listaTolerante() {
        String completa = TARJETA_JSON;
        String minima = "{\"id\":\"min1\"}";
        String nula = "{\"id\":\"nul1\",\"card_number\":null,\"holder_name\":null,\"expiration_month\":12,"
                + "\"expiration_year\":2029,\"brand\":null,\"bank_name\":null,\"type\":null}";
        String corta = "{\"id\":\"cor1\",\"card_number\":\"12\",\"brand\":\"american_express\",\"type\":\"debit\"}";
        String sinId = "{\"card_number\":\"411111XXXXXX9999\"}";
        servidor.expect(requestTo(TARJETAS + "?offset=0&limit=10"))
                .andRespond(withSuccess("[" + completa + "," + minima + "," + nula + "," + corta + "," + sinId + "]",
                        MediaType.APPLICATION_JSON));

        List<Tarjeta> tarjetas = adaptador.listarTarjetas(CLIENTE_OPENPAY);

        assertThat(tarjetas).containsExactly(
                new Tarjeta("k9x2abc", "visa", "1111", "ANA PEREZ", "12", "29", "Banco de Prueba", "credit"),
                new Tarjeta("min1", null, null, null, null, null, null, null),
                // El mes y el año numéricos se leen como texto.
                new Tarjeta("nul1", null, null, null, "12", "2029", null, null),
                new Tarjeta("cor1", "american_express", null, null, null, null, null, "debit"));
    }

    @Test
    @DisplayName("listarTarjetas: una respuesta que no es una lista, o un error de la pasarela, es PasarelaNoDisponibleException")
    void listaConErrores() {
        servidor.expect(requestTo(TARJETAS + "?offset=0&limit=10"))
                .andRespond(withSuccess("{\"tarjetas\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adaptador.listarTarjetas(CLIENTE_OPENPAY))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        servidor.reset();
        servidor.expect(requestTo(TARJETAS + "?offset=0&limit=10")).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON).body(error(404, 1005, "no existe")));
        assertThatThrownBy(() -> adaptador.listarTarjetas(CLIENTE_OPENPAY))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    // ---- eliminarTarjeta ----

    @Test
    @DisplayName("eliminarTarjeta: DELETE /customers/{id}/cards/{tarjeta} y 204 sin cuerpo")
    void borra() {
        servidor.expect(requestTo(TARJETAS + "/k9x2abc")).andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Authorization", containsString("Basic ")))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        adaptador.eliminarTarjeta(CLIENTE_OPENPAY, "k9x2abc");

        servidor.verify();
    }

    @Test
    @DisplayName("eliminarTarjeta: cualquier 404 (con el error 1005, con otro código o sin cuerpo) es 404 TARJETA_NO_ENCONTRADA; un 5xx es PasarelaNoDisponibleException")
    void borraUnaTarjetaInexistente() {
        servidor.expect(requestTo(TARJETAS + "/nohay")).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON).body(error(404, 1005, "The card does not exist")));
        assertThatThrownBy(() -> adaptador.eliminarTarjeta(CLIENTE_OPENPAY, "nohay"))
                .isInstanceOfSatisfying(RecursoNoEncontradoException.class, e -> {
                    assertThat(e.codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA);
                    assertThat(e.getMessage()).isEqualTo("No se encontró la tarjeta.");
                });

        // Un 404 con otro código de error.
        servidor.reset();
        servidor.expect(requestTo(TARJETAS + "/nohay")).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON).body(error(404, 1002, "Not found")));
        assertThatThrownBy(() -> adaptador.eliminarTarjeta(CLIENTE_OPENPAY, "nohay"))
                .isInstanceOfSatisfying(RecursoNoEncontradoException.class,
                        e -> assertThat(e.codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA));

        // Un 404 sin cuerpo.
        servidor.reset();
        servidor.expect(requestTo(TARJETAS + "/nohay")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> adaptador.eliminarTarjeta(CLIENTE_OPENPAY, "nohay"))
                .isInstanceOfSatisfying(RecursoNoEncontradoException.class,
                        e -> assertThat(e.codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA));

        servidor.reset();
        servidor.expect(requestTo(TARJETAS + "/k9x2abc")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> adaptador.eliminarTarjeta(CLIENTE_OPENPAY, "k9x2abc"))
                .isInstanceOf(PasarelaNoDisponibleException.class);
    }

    @Test
    @DisplayName("los identificadores van como variables de la URL: un id con barra o caracteres especiales se codifica")
    void codificaLosIdentificadores() {
        servidor.expect(requestTo(CLIENTES + "/c%2F..%2Fx/cards/t%3Fy%3D1")).andExpect(method(HttpMethod.DELETE))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        adaptador.eliminarTarjeta("c/../x", "t?y=1");

        servidor.verify();
    }

    // ---- Registro ----

    @Test
    @DisplayName("el registro no contiene tokens, sesiones de dispositivo, llaves ni cuerpos, ni siquiera en los errores")
    void noRegistraDatosSensibles() {
        servidor.expect(requestTo(TARJETAS)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_JSON).body(error(422, 2004, "invalid card number")));
        servidor.expect(requestTo(TARJETAS)).andRespond(request -> {
            throw new IOException("tiempo agotado");
        });

        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(ReglaDeNegocioException.class);
        assertThatThrownBy(() -> adaptador.guardarTarjeta(CLIENTE_OPENPAY, TOKEN, SESION))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(registro.list).isNotEmpty().allSatisfy(evento -> {
            String texto = evento.getFormattedMessage();
            assertThat(texto).doesNotContain(TOKEN).doesNotContain(SESION).doesNotContain(LLAVE)
                    .doesNotContain("pk_prueba");
        });
        assertThat(registro.list).anySatisfy(evento -> assertThat(evento.getFormattedMessage())
                .contains("422", "2004", "req-9"));
    }

    @Test
    @DisplayName("al crearse valida la configuración igual que el adaptador de pagos: sin llave privada no arranca")
    void validaLaConfiguracion() {
        assertThatThrownBy(() -> new OpenpayTarjetasAdapter(new OpenpayProperties("mprueba", "", null, BASE,
                "example.com", Duration.ofSeconds(5), Duration.ofSeconds(20)), RestClient.builder()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("OPENPAY_PRIVATE_KEY");
    }
}
