package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * Flujo HTTP del pago en línea con el modo {@code openpay} activo, sin llamar jamás a Openpay: las llaves son falsas
 * (solo pasan la validación de arranque) y la pasarela real se reemplaza por una pasarela falsa {@code @Primary}.
 *
 * <p>Las propiedades de {@code @SpringBootTest} prevalecen sobre el archivo {@code .env} local y sobre las variables
 * de entorno, así que esta prueba nunca usa las llaves reales del desarrollador. Como cambian la configuración, esta
 * clase tiene su propio contexto de Spring (con sus propios contenedores).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
                "crediya.pagos.pasarela=openpay",
                "crediya.pagos.openpay.merchant-id=mprueba",
                "crediya.pagos.openpay.private-key=sk_prueba",
                "crediya.pagos.url-retorno=http://sitio.prueba"})
@Import(PagoEnLineaOpenpayIT.PasarelaFalsaConfiguracion.class)
class PagoEnLineaOpenpayIT extends IntegracionBase {

    /** Pasarela falsa: cuenta las llamadas, entrega URLs predecibles y puede fallar la próxima vez. */
    static final class PasarelaFalsa implements PasarelaPagosPort {
        final AtomicInteger cobrosCreados = new AtomicInteger();
        final AtomicBoolean fallarLaProxima = new AtomicBoolean();
        final List<SolicitudCobro> solicitudes = new ArrayList<>();

        @Override
        public String nombre() {
            return "falsa";
        }

        @Override
        public synchronized CobroCreado crearCobro(SolicitudCobro solicitud) {
            if (fallarLaProxima.getAndSet(false)) {
                throw new PasarelaNoDisponibleException();
            }
            solicitudes.add(solicitud);
            int numero = cobrosCreados.incrementAndGet();
            return new CobroCreado("falso-" + numero, "https://pasarela.prueba/pagar/falso-" + numero);
        }

        @Override
        public ResultadoCobro consultarCobro(String transaccionId) {
            return new ResultadoCobro(EstadoCobro.PENDIENTE, null);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PasarelaFalsaConfiguracion {
        @Bean
        @Primary
        PasarelaFalsa pasarelaFalsa() {
            return new PasarelaFalsa();
        }
    }

    @Autowired
    PasarelaFalsa pasarelaFalsa;

    @BeforeEach
    void reiniciarLaPasarelaFalsa() {
        pasarelaFalsa.fallarLaProxima.set(false);
    }

    private Respuesta pagarEnLinea(UUID creditoId, int cuota, String token) throws Exception {
        return enviar("POST", "/api/creditos/" + creditoId + "/cuotas/" + cuota + "/pago-en-linea", token, null);
    }

    @Test
    @DisplayName("GET /api/creditos/pagos/pasarela informa openpay")
    void informaLaPasarela() throws Exception {
        Respuesta respuesta = enviar("GET", "/api/creditos/pagos/pasarela", tokenCliente(clienteUnico("PAS")), null);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("pasarela").asString()).isEqualTo("openpay");
    }

    @Test
    @DisplayName("iniciar dos veces: el mismo intento vuelve y la pasarela se llama una sola vez")
    void iniciarDosVecesEsIdempotente() throws Exception {
        String cliente = clienteUnico("OPEN");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        int antes = pasarelaFalsa.cobrosCreados.get();

        Respuesta primera = pagarEnLinea(creditoId, 1, token);
        Respuesta segunda = pagarEnLinea(creditoId, 1, token);

        assertThat(primera.estado()).as(primera.texto()).isEqualTo(200);
        assertThat(segunda.estado()).as(segunda.texto()).isEqualTo(200);
        assertThat(segunda.texto()).isEqualTo(primera.texto());
        assertThat(primera.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(primera.json().get("numeroCuota").asInt()).isEqualTo(1);
        assertThat(primera.json().get("creditoId").asString()).isEqualTo(creditoId.toString());
        assertThat(primera.json().get("urlPago").asString()).startsWith("https://pasarela.prueba/pagar/falso-");
        assertThat(primera.texto()).contains("\"valor\":936496.68");
        assertThat(pasarelaFalsa.cobrosCreados.get() - antes).isEqualTo(1);

        // La pasarela recibió la referencia del intento, la URL de retorno armada en el servidor y el valor completo.
        PasarelaPagosPort.SolicitudCobro solicitud = pasarelaFalsa.solicitudes.get(pasarelaFalsa.solicitudes.size() - 1);
        String intentoId = primera.json().get("intentoId").asString();
        assertThat(solicitud.referencia().toString()).isEqualTo(intentoId);
        assertThat(solicitud.urlRetorno()).isEqualTo("http://sitio.prueba/creditos/pagos/" + intentoId);
        assertThat(solicitud.valor().valor()).isEqualByComparingTo("936496.68");
        assertThat(solicitud.pagador().clienteId().valor()).isEqualTo(cliente);

        // En la base: un solo intento pendiente con el cobro registrado, y la cuota sigue sin pagar.
        List<String> estados = jdbc.queryForList(
                "SELECT estado FROM intentos_pago WHERE credito_id = ?", String.class, creditoId);
        assertThat(estados).containsExactly("PENDIENTE");
        Respuesta detalle = enviar("GET", "/api/creditos/" + creditoId, token, null);
        assertThat(detalle.json().get("cuotas").get(0).get("estado").asString()).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("el pago simulado se rechaza con 409 PAGO_SIMULADO_DESHABILITADO y la cuota no se paga")
    void elPagoSimuladoEstaDeshabilitado() throws Exception {
        String cliente = clienteUnico("SIM");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);

        assertCodigo(pagar(creditoId, 1, token, "llave-" + UUID.randomUUID()), 409, "PAGO_SIMULADO_DESHABILITADO");

        Respuesta detalle = enviar("GET", "/api/creditos/" + creditoId, token, null);
        assertThat(detalle.json().get("cuotas").get(0).get("estado").asString()).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("si la pasarela falla: 503 PASARELA_NO_DISPONIBLE, el intento queda FALLIDO y el reintento funciona")
    void falloDeLaPasarelaYReintento() throws Exception {
        String cliente = clienteUnico("FALLA");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        pasarelaFalsa.fallarLaProxima.set(true);

        assertCodigo(pagarEnLinea(creditoId, 1, token), 503, "PASARELA_NO_DISPONIBLE");
        assertThat(jdbc.queryForList("SELECT estado FROM intentos_pago WHERE credito_id = ?", String.class, creditoId))
                .containsExactly("FALLIDO");

        Respuesta reintento = pagarEnLinea(creditoId, 1, token);

        assertThat(reintento.estado()).as(reintento.texto()).isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT estado FROM intentos_pago WHERE credito_id = ? ORDER BY creado_en",
                String.class, creditoId)).containsExactly("FALLIDO", "PENDIENTE");
    }

    @Test
    @DisplayName("el crédito de otro cliente responde 404 y una cuota fuera de orden 422, sin crear cobros")
    void aislamientoYReglas() throws Exception {
        String dueno = clienteUnico("DUE");
        UUID creditoId = crearCredito(dueno);
        int antes = pasarelaFalsa.cobrosCreados.get();

        assertCodigo(pagarEnLinea(creditoId, 1, tokenCliente(clienteUnico("OTR"))), 404, "CREDITO_NO_ENCONTRADO");
        assertCodigo(pagarEnLinea(creditoId, 3, tokenCliente(dueno)), 422, "CUOTA_FUERA_DE_ORDEN");
        assertCodigo(pagarEnLinea(creditoId, 99, tokenCliente(dueno)), 404, "CUOTA_NO_ENCONTRADA");

        assertThat(pasarelaFalsa.cobrosCreados.get()).isEqualTo(antes);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id = ?", Integer.class,
                creditoId)).isZero();
    }

    @Test
    @DisplayName("un analista no puede iniciar un pago en línea: 403")
    void analistaNoPuede() throws Exception {
        UUID creditoId = crearCredito(clienteUnico("ANA"));

        assertCodigo(pagarEnLinea(creditoId, 1, new TokensDePrueba(jwt.secret()).analista()), 403, "ACCESO_DENEGADO");
    }
}
