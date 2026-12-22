package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.domain.IntentoPagoId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
 * Flujo HTTP del pago en línea (iniciar, confirmar y reconciliar) con el modo {@code openpay} activo, sin llamar jamás a Openpay: las llaves son falsas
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
                // Vacía a propósito: aquí se prueba el modo openpay sin tarjetas guardadas. Sin esta línea, la llave
                // pública del archivo .env local activaría las tarjetas y la prueba dependería de cada computador.
                "crediya.pagos.openpay.llave-publica=",
                "crediya.pagos.url-retorno=http://sitio.prueba",
                // El reconciliador programado se apaga para que las pruebas sean deterministas: la prueba de
                // reconciliación invoca su caso de uso a mano.
                "crediya.pagos.reconciliacion.habilitada=false"})
@Import(PagoEnLineaOpenpayIT.PasarelaFalsaConfiguracion.class)
class PagoEnLineaOpenpayIT extends IntegracionBase {

    /**
     * Pasarela falsa: cuenta las llamadas, entrega URLs predecibles, puede fallar la próxima vez y responde a cada
     * consulta con el resultado que la prueba fije para ese cobro (por defecto, pendiente).
     */
    static final class PasarelaFalsa implements PasarelaPagosPort {
        final AtomicInteger cobrosCreados = new AtomicInteger();
        final AtomicInteger consultas = new AtomicInteger();
        final AtomicBoolean fallarLaProxima = new AtomicBoolean();
        final AtomicBoolean fallarConsultas = new AtomicBoolean();
        final List<SolicitudCobro> solicitudes = new ArrayList<>();
        final Map<String, ResultadoCobro> resultados = new ConcurrentHashMap<>();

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
        public ResultadoCobro consultarCobro(IntentoPagoId referencia) {
            consultas.incrementAndGet();
            if (fallarConsultas.get()) {
                throw new PasarelaNoDisponibleException();
            }
            return resultados.getOrDefault(referencia.toString(), new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        }

        /** Aquí se prueba el pago en la página, que nunca la cierra; lo hace el pago con tarjeta guardada. */
        @Override
        public boolean cerrarPagina(String transaccionId) {
            return true;
        }

        /** Fija lo que la pasarela responderá al consultar los cobros de ese intento (su referencia es el intento). */
        void responder(String intentoId, EstadoCobro estado, String motivo) {
            resultados.put(intentoId, new ResultadoCobro(estado, motivo));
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
    @Autowired
    ReconciliarPagosEnLineaUseCase reconciliador;

    @BeforeEach
    void reiniciarLaPasarelaFalsa() {
        pasarelaFalsa.fallarLaProxima.set(false);
        pasarelaFalsa.fallarConsultas.set(false);
    }

    private Respuesta confirmar(String intentoId, String token) throws Exception {
        return enviar("POST", "/api/creditos/pagos/intentos/" + intentoId + "/confirmacion", token, null);
    }

    private String estadoDelIntento(String intentoId) {
        return jdbc.queryForObject("SELECT estado FROM intentos_pago WHERE id = ?::uuid", String.class, intentoId);
    }

    private int eventosPagoAplicado(UUID creditoId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE tipo = 'pago.aplicado' AND datos LIKE ?",
                Integer.class, "%" + creditoId + "%");
    }

    private String estadoDeLaCuota(UUID creditoId, int numero, String token) throws Exception {
        Respuesta detalle = enviar("GET", "/api/creditos/" + creditoId, token, null);
        return detalle.json().get("cuotas").get(numero - 1).get("estado").asString();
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
        // Los plazos salen de la creación del intento: la página cierra a la hora (vigencia-intento); ese cierre es también el
        // plazo para pagar en efectivo, así que la solicitud ya no lleva un plazo aparte.
        Instant creado = jdbc.queryForObject("SELECT creado_en FROM intentos_pago WHERE id = ?::uuid",
                java.sql.Timestamp.class, intentoId).toInstant();
        // La base de datos guarda microsegundos y el reloj nanosegundos: se compara con 1 ms de tolerancia.
        assertThat(Duration.between(creado, solicitud.cierraPagina())).isCloseTo(Duration.ofMinutes(60),
                Duration.ofMillis(1));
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

    // ---- Confirmación y reconciliación ----

    @Test
    @DisplayName("iniciar, la pasarela completa el cobro y confirmar: la cuota queda pagada y pago.aplicado sale una sola vez")
    void confirmarAplicaElPagoUnaSolaVez() throws Exception {
        String cliente = clienteUnico("CONF");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);

        Respuesta primera = confirmar(intentoId, token);

        assertThat(primera.estado()).as(primera.texto()).isEqualTo(200);
        assertThat(primera.json().get("intentoId").asString()).isEqualTo(intentoId);
        assertThat(primera.json().get("creditoId").asString()).isEqualTo(creditoId.toString());
        assertThat(primera.json().get("numeroCuota").asInt()).isEqualTo(1);
        assertThat(primera.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(primera.json().get("urlPago").isNull()).isTrue();
        assertThat(primera.json().get("motivo").isNull()).isTrue();
        assertThat(primera.texto()).contains("\"valor\":936496.68");
        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PAGADA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isEqualTo(1);
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);

        // Confirmar de nuevo: la misma respuesta, sin tocar la pasarela ni aplicar otro pago.
        int consultasAntes = pasarelaFalsa.consultas.get();
        Respuesta segunda = confirmar(intentoId, token);

        assertThat(segunda.estado()).as(segunda.texto()).isEqualTo(200);
        assertThat(segunda.texto()).isEqualTo(primera.texto());
        assertThat(pasarelaFalsa.consultas.get()).isEqualTo(consultasAntes);
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("dos confirmaciones simultáneas del mismo intento aplican el pago una sola vez (bloqueo de la fila)")
    void confirmacionesSimultaneas() throws Exception {
        String cliente = clienteUnico("CONC");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);

        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            Future<Respuesta> a = hilos.submit(() -> confirmar(intentoId, token));
            Future<Respuesta> b = hilos.submit(() -> confirmar(intentoId, token));
            for (Respuesta respuesta : List.of(a.get(), b.get())) {
                assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
                assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
            }
        } finally {
            hilos.shutdownNow();
        }

        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("el reconciliador confirma un pendiente al que el cliente no volvió y aplica el pago una sola vez")
    void elReconciliadorConfirma() throws Exception {
        String cliente = clienteUnico("RECON");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);
        // Antes de la edad mínima (2 min) el reconciliador no lo mira: se lo envejece 10 minutos.
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '10 minutes' WHERE id = ?::uuid",
                intentoId);

        ReconciliarPagosEnLineaUseCase.Resumen resumen = reconciliador.reconciliar();

        assertThat(resumen.cambiados()).isGreaterThanOrEqualTo(1);
        assertThat(resumen.fallidos()).isZero();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);

        // Otra pasada, y luego confirmar desde la página de retorno: el pago no se vuelve a aplicar.
        reconciliador.reconciliar();
        Respuesta confirmacion = confirmar(intentoId, token);
        assertThat(confirmacion.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("el reconciliador vence un intento más viejo que la vigencia que la pasarela aún reporta pendiente")
    void elReconciliadorVenceUnIntento() throws Exception {
        String cliente = clienteUnico("VENC");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        // Más viejo que la vigencia (60 min) y dentro de la ventana (48 h); la pasarela sigue diciendo "pendiente".
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '2 hours' WHERE id = ?::uuid", intentoId);

        reconciliador.reconciliar();

        assertThat(estadoDelIntento(intentoId)).isEqualTo("RECHAZADO");
        Respuesta confirmacion = confirmar(intentoId, token);
        assertThat(confirmacion.json().get("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(confirmacion.json().get("motivo").asString())
                .isEqualTo("El intento de pago venció sin completarse. Inicie un nuevo pago.");
        assertThat(confirmacion.json().get("urlPago").isNull()).isTrue();
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();
    }

    @Test
    @DisplayName("confirmar con el cobro rechazado: RECHAZADO con el motivo, la cuota sigue sin pagar y el cliente puede reintentar")
    void confirmarUnRechazo() throws Exception {
        String cliente = clienteUnico("RECH");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.RECHAZADO, "Fondos insuficientes");

        Respuesta rechazo = confirmar(intentoId, token);

        assertThat(rechazo.estado()).as(rechazo.texto()).isEqualTo(200);
        assertThat(rechazo.json().get("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(rechazo.json().get("motivo").asString()).isEqualTo("Fondos insuficientes");
        assertThat(rechazo.json().get("urlPago").isNull()).isTrue();
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();

        Respuesta reintento = pagarEnLinea(creditoId, 1, token);
        assertThat(reintento.estado()).as(reintento.texto()).isEqualTo(200);
        assertThat(reintento.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(reintento.json().get("intentoId").asString()).isNotEqualTo(intentoId);
    }

    @Test
    @DisplayName("confirmar con el cobro todavía pendiente: sigue PENDIENTE con su URL de pago y sin motivo")
    void confirmarUnPendiente() throws Exception {
        String cliente = clienteUnico("PEND");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        Respuesta inicio = pagarEnLinea(creditoId, 1, token);

        Respuesta confirmacion = confirmar(inicio.json().get("intentoId").asString(), token);

        assertThat(confirmacion.estado()).as(confirmacion.texto()).isEqualTo(200);
        assertThat(confirmacion.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(confirmacion.json().get("urlPago").asString()).isEqualTo(inicio.json().get("urlPago").asString());
        assertThat(confirmacion.json().get("motivo").isNull()).isTrue();
    }

    @Test
    @DisplayName("con un pago en marcha: confirmar e iniciar responden PENDIENTE sin URL y con motivo, sin crear otra página ni vencer el intento")
    void conUnPagoEnMarcha() throws Exception {
        String cliente = clienteUnico("MARC");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        // Más viejo que la vigencia del intento (60 min) pero dentro de la del pago en curso (2 h): sigue en marcha.
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '90 minutes' WHERE id = ?::uuid",
                intentoId);
        pasarelaFalsa.responder(intentoId, EstadoCobro.EN_PROCESO, null);
        int antes = pasarelaFalsa.cobrosCreados.get();

        Respuesta confirmacion = confirmar(intentoId, token);
        Respuesta reinicio = pagarEnLinea(creditoId, 1, token);

        for (Respuesta respuesta : new Respuesta[] {confirmacion, reinicio}) {
            assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
            assertThat(respuesta.json().get("intentoId").asString()).isEqualTo(intentoId);
            assertThat(respuesta.json().get("estado").asString()).isEqualTo("PENDIENTE");
            assertThat(respuesta.json().get("urlPago").isNull()).isTrue();
            assertThat(respuesta.json().get("motivo").asString()).startsWith("Tiene un pago en curso.");
        }
        assertThat(pasarelaFalsa.cobrosCreados.get()).isEqualTo(antes);
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PENDIENTE");

        // El reconciliador tampoco lo cierra mientras esté dentro de la vigencia del pago en curso.
        reconciliador.reconciliar();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");

        // Cuando la pasarela lo completa, la siguiente confirmación aplica el pago una sola vez.
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);
        Respuesta aprobado = confirmar(intentoId, token);
        assertThat(aprobado.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("un pago en marcha más viejo que la vigencia del pago en curso: el reconciliador lo cierra como RECHAZADO")
    void elReconciliadorCierraUnPagoEnMarchaAbandonado() throws Exception {
        String cliente = clienteUnico("ABAN");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        // Más viejo que la vigencia del pago en curso (2 h) y dentro de la ventana (48 h).
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '3 hours' WHERE id = ?::uuid", intentoId);
        pasarelaFalsa.responder(intentoId, EstadoCobro.EN_PROCESO, null);

        reconciliador.reconciliar();

        assertThat(estadoDelIntento(intentoId)).isEqualTo("RECHAZADO");
        Respuesta confirmacion = confirmar(intentoId, token);
        assertThat(confirmacion.json().get("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(confirmacion.json().get("motivo").asString())
                .isEqualTo("Openpay no confirmó el pago dentro del plazo. Si no alcanzó a pagar, inicie un nuevo pago.");
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();
    }

    @Test
    @DisplayName("iniciar un pago cuando el intento anterior sigue en marcha pasada la vigencia del pago en curso: se cierra y se crea uno nuevo")
    void iniciarCierraUnPagoEnMarchaAbandonado() throws Exception {
        String cliente = clienteUnico("REAB");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '3 hours' WHERE id = ?::uuid", intentoId);
        pasarelaFalsa.responder(intentoId, EstadoCobro.EN_PROCESO, null);

        Respuesta nuevo = pagarEnLinea(creditoId, 1, token);

        assertThat(nuevo.estado()).as(nuevo.texto()).isEqualTo(200);
        assertThat(nuevo.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(nuevo.json().get("intentoId").asString()).isNotEqualTo(intentoId);
        assertThat(nuevo.json().get("urlPago").asString()).startsWith("https://pasarela.prueba/pagar/");
        assertThat(estadoDelIntento(intentoId)).isEqualTo("RECHAZADO");
    }

    @Test
    @DisplayName("iniciar de nuevo cuando el cobro ya se completó: 200 APROBADO sin URL de pago y el pago aplicado una vez")
    void iniciarConElCobroYaCompletado() throws Exception {
        String cliente = clienteUnico("REUS");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);
        int cobrosAntes = pasarelaFalsa.cobrosCreados.get();

        Respuesta respuesta = pagarEnLinea(creditoId, 1, token);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("intentoId").asString()).isEqualTo(intentoId);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(respuesta.json().get("urlPago").isNull()).isTrue();
        assertThat(pasarelaFalsa.cobrosCreados.get()).isEqualTo(cobrosAntes);
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("el intento de otro cliente y uno inexistente responden 404 CREDITO_NO_ENCONTRADO, sin llamar a la pasarela")
    void confirmarUnIntentoAjeno() throws Exception {
        String dueno = clienteUnico("AJEN");
        UUID creditoId = crearCredito(dueno);
        String intentoId = pagarEnLinea(creditoId, 1, tokenCliente(dueno)).json().get("intentoId").asString();
        String otro = tokenCliente(clienteUnico("OTRO"));
        int consultasAntes = pasarelaFalsa.consultas.get();

        Respuesta ajeno = confirmar(intentoId, otro);
        Respuesta inexistente = confirmar(UUID.randomUUID().toString(), otro);

        assertCodigo(ajeno, 404, "CREDITO_NO_ENCONTRADO");
        assertCodigo(inexistente, 404, "CREDITO_NO_ENCONTRADO");
        assertThat(pasarelaFalsa.consultas.get()).isEqualTo(consultasAntes);
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");
        assertCodigo(confirmar("no-es-un-uuid", otro), 400, "DATOS_INVALIDOS");
    }

    @Test
    @DisplayName("confirmar con la pasarela caída: 503 PASARELA_NO_DISPONIBLE y el intento no cambia")
    void confirmarConLaPasarelaCaida() throws Exception {
        String cliente = clienteUnico("CAID");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.fallarConsultas.set(true);

        assertCodigo(confirmar(intentoId, token), 503, "PASARELA_NO_DISPONIBLE");
        // Iniciar de nuevo también consulta antes de reutilizar: mismo 503 y nada cambia.
        assertCodigo(pagarEnLinea(creditoId, 1, token), 503, "PASARELA_NO_DISPONIBLE");

        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id = ?", Integer.class,
                creditoId)).isEqualTo(1);
        assertThat(estadoDeLaCuota(creditoId, 1, token)).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("un analista no puede confirmar un pago en línea: 403")
    void analistaNoConfirma() throws Exception {
        assertCodigo(confirmar(UUID.randomUUID().toString(), new TokensDePrueba(jwt.secret()).analista()), 403,
                "ACCESO_DENEGADO");
    }

    @Test
    @DisplayName("si la cuota ya estaba pagada cuando la pasarela aprobó el cobro: APROBADO con la nota de reembolso manual y un solo pago")
    void cuotaPagadaPorOtroCamino() throws Exception {
        String cliente = clienteUnico("DOBLE");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String intentoId = pagarEnLinea(creditoId, 1, token).json().get("intentoId").asString();
        pasarelaFalsa.responder(intentoId, EstadoCobro.APROBADO, null);
        // La cuota se paga por otro camino (por ejemplo, el pago simulado de antes de cambiar de modo).
        jdbc.update("UPDATE cuotas SET estado = 'PAGADA', pagada_en = now() WHERE credito_id = ? AND numero = 1",
                creditoId);

        Respuesta respuesta = confirmar(intentoId, token);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(respuesta.json().get("motivo").asString()).contains("reembolso manual");
        assertThat(respuesta.json().get("urlPago").isNull()).isTrue();
        assertThat(eventosPagoAplicado(creditoId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isZero();
    }

    @Test
    @DisplayName("openpay sin OPENPAY_PUBLIC_KEY: tarjetas es nulo en la pasarela y las tarjetas responden 409 TARJETAS_NO_DISPONIBLES")
    void tarjetasSinLlavePublica() throws Exception {
        String token = tokenCliente(clienteUnico("TARSIN"));

        Respuesta pasarela = enviar("GET", "/api/creditos/pagos/pasarela", token, null);
        assertThat(pasarela.json().get("pasarela").asString()).isEqualTo("openpay");
        assertThat(pasarela.json().get("tarjetas").isNull()).isTrue();
        assertCodigo(enviar("GET", "/api/creditos/tarjetas", token, null), 409, "TARJETAS_NO_DISPONIBLES");
        assertCodigo(enviarJson("POST", "/api/creditos/tarjetas", token,
                "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"sesion1\"}"), 409, "TARJETAS_NO_DISPONIBLES");
    }
}
