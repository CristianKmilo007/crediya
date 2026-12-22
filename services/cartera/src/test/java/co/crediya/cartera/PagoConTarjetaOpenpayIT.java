package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.Resultado;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.MetodoPagoIntento;
import java.math.BigDecimal;
import java.time.Instant;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.Tarjeta;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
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
 * Pagar una cuota con una tarjeta guardada, de punta a punta con {@code openpay} activo y la llave pública configurada, sin
 * llamar jamás a Openpay: las llaves son falsas y las dos pasarelas (la de tarjetas y la de la página de pago) se
 * reemplazan por dobles {@code @Primary}. El doble de tarjetas responde a cada cobro con lo que la prueba fije, y puede
 * detenerlo a mitad de camino para provocar dos peticiones simultáneas.
 *
 * <p>Se comprueba, con la base de datos, el outbox y el reconciliador reales, que la cuota se paga una sola vez
 * ({@code pago.aplicado} una vez), que un cobro incierto lo resuelve el reconciliador y que las reglas de los intentos
 * pendientes se cumplen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
                "crediya.pagos.pasarela=openpay",
                "crediya.pagos.openpay.merchant-id=mprueba",
                "crediya.pagos.openpay.private-key=sk_privada_de_prueba",
                "crediya.pagos.openpay.llave-publica=pk_publica_de_prueba",
                "crediya.pagos.url-retorno=http://sitio.prueba",
                "crediya.pagos.reconciliacion.habilitada=false"})
@Import(PagoConTarjetaOpenpayIT.PasarelasFalsasConfiguracion.class)
class PagoConTarjetaOpenpayIT extends IntegracionBase {

    private static final String SESION = "sesion_ABC-123";

    /** Pasarela de la página de pago falsa: crea páginas predecibles y responde a las consultas con lo que se fije. */
    static final class PaginaFalsa implements PasarelaPagosPort {
        final AtomicInteger cobrosCreados = new AtomicInteger();
        final Map<String, ResultadoCobro> resultados = new ConcurrentHashMap<>();
        /** Si es verdadero, la pasarela no permite cerrar la página de pago. */
        volatile boolean negarCierre;
        /** Si no es nulo, se ejecuta una sola vez mientras la página se está cerrando: es otra petición que avanza. */
        volatile Runnable alCerrar;

        @Override
        public String nombre() {
            return "falsa";
        }

        @Override
        public CobroCreado crearCobro(SolicitudCobro solicitud) {
            int numero = cobrosCreados.incrementAndGet();
            return new CobroCreado("falso-" + numero, "https://pasarela.prueba/pagar/falso-" + numero);
        }

        @Override
        public ResultadoCobro consultarCobro(IntentoPagoId referencia) {
            return resultados.getOrDefault(referencia.toString(), new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        }

        @Override
        public boolean cerrarPagina(String transaccionId) {
            Runnable hacer = alCerrar;
            if (hacer != null) {
                alCerrar = null;
                hacer.run();
            }
            return !negarCierre;
        }

        void responder(String intentoId, EstadoCobro estado, String motivo) {
            resultados.put(intentoId, new ResultadoCobro(estado, motivo));
        }
    }

    /** Pasarela de tarjetas falsa: guarda tarjetas por cliente y cobra con el resultado que la prueba fije. */
    static final class TarjetasFalsas implements TarjetasPasarelaPort {
        final AtomicInteger clientesCreados = new AtomicInteger();
        final AtomicInteger tarjetasCreadas = new AtomicInteger();
        final Map<String, List<Tarjeta>> tarjetas = new ConcurrentHashMap<>();
        final List<SolicitudCobroConTarjeta> cobros = new ArrayList<>();
        volatile ResultadoCobroConTarjeta siguiente;
        /** Si no es nulo, el cobro avisa que llegó ({@link #llego}) y espera a que la prueba lo suelte. */
        volatile CountDownLatch soltar;
        final CountDownLatch llego = new CountDownLatch(1);
        /** Si no es nulo, se ejecuta con la solicitud mientras el cobro está en vuelo, antes de responder. */
        volatile Consumer<SolicitudCobroConTarjeta> durante;

        @Override
        public String nombre() {
            return "falsa";
        }

        @Override
        public String crearOBuscarCliente(ClienteId clienteId, String nombreCliente) {
            return "cust" + clientesCreados.incrementAndGet();
        }

        @Override
        public java.util.Optional<String> buscarCliente(ClienteId clienteId) {
            // Esta prueba nunca lista a un cliente que la base de datos no conozca.
            return java.util.Optional.empty();
        }

        @Override
        public Tarjeta guardarTarjeta(String clientePasarelaId, String tokenId, String deviceSessionId) {
            Tarjeta tarjeta = new Tarjeta("tar" + tarjetasCreadas.incrementAndGet() + "x", "visa", "1111", "ANA PEREZ",
                    "12", "29", "Banco de Prueba", "credit");
            tarjetas.computeIfAbsent(clientePasarelaId, k -> new ArrayList<>()).add(tarjeta);
            return tarjeta;
        }

        @Override
        public List<Tarjeta> listarTarjetas(String clientePasarelaId) {
            return List.copyOf(tarjetas.getOrDefault(clientePasarelaId, List.of()));
        }

        @Override
        public void eliminarTarjeta(String clientePasarelaId, String tarjetaId) {
            tarjetas.getOrDefault(clientePasarelaId, new ArrayList<>()).removeIf(t -> t.id().equals(tarjetaId));
        }

        @Override
        public java.util.Optional<Tarjeta> buscarTarjeta(String clientePasarelaId, String tarjetaId) {
            return tarjetas.getOrDefault(clientePasarelaId, List.of()).stream()
                    .filter(t -> t.id().equals(tarjetaId)).findFirst();
        }

        @Override
        public ResultadoCobroConTarjeta cobrarConTarjeta(String clientePasarelaId, SolicitudCobroConTarjeta solicitud) {
            synchronized (cobros) {
                cobros.add(solicitud);
            }
            CountDownLatch espera = soltar;
            if (espera != null) {
                llego.countDown();
                try {
                    espera.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Consumer<SolicitudCobroConTarjeta> hacer = durante;
            if (hacer != null) {
                hacer.accept(solicitud);
            }
            return siguiente;
        }

        int cantidadDeCobros() {
            synchronized (cobros) {
                return cobros.size();
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PasarelasFalsasConfiguracion {
        @Bean
        @Primary
        PaginaFalsa paginaFalsa() {
            return new PaginaFalsa();
        }

        @Bean
        @Primary
        TarjetasFalsas tarjetasFalsas() {
            return new TarjetasFalsas();
        }
    }

    @Autowired
    PaginaFalsa pagina;
    @Autowired
    TarjetasFalsas falsas;
    @Autowired
    ReconciliarPagosEnLineaUseCase reconciliador;
    @Autowired
    IntentoPagoRepositoryPort repositorioDeIntentos;

    @BeforeEach
    void reiniciar() {
        falsas.siguiente = null;
        falsas.soltar = null;
        falsas.durante = null;
        pagina.negarCierre = false;
        pagina.alCerrar = null;
    }

    private static ResultadoCobroConTarjeta resultado(Resultado r, String id, String url, String motivo) {
        return new ResultadoCobroConTarjeta(r, id, url, motivo);
    }

    /** Guarda una tarjeta del cliente por la API y devuelve su identificador. */
    private String guardarTarjeta(String token) throws Exception {
        Respuesta guardada = enviarJson("POST", "/api/creditos/tarjetas", token,
                "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"" + SESION + "\"}");
        assertThat(guardada.estado()).as(guardada.texto()).isEqualTo(201);
        return guardada.json().get("id").asString();
    }

    private Respuesta pagarConTarjeta(UUID creditoId, int cuota, String token, String tarjetaId) throws Exception {
        return enviarJson("POST", "/api/creditos/" + creditoId + "/cuotas/" + cuota + "/pago-con-tarjeta", token,
                "{\"tarjetaId\":\"" + tarjetaId + "\",\"deviceSessionId\":\"" + SESION + "\"}");
    }

    private String estadoDelIntento(String intentoId) {
        return jdbc.queryForObject("SELECT estado FROM intentos_pago WHERE id = ?::uuid", String.class, intentoId);
    }

    private int eventosPagoAplicado(UUID creditoId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE tipo = 'pago.aplicado' AND datos LIKE ?",
                Integer.class, "%" + creditoId + "%");
    }

    private String estadoDeLaCuota(UUID creditoId, String token) throws Exception {
        return enviar("GET", "/api/creditos/" + creditoId, token, null).json().get("cuotas").get(0).get("estado")
                .asString();
    }

    @Test
    @DisplayName("cobro completado: 200 APROBADO, la cuota queda pagada y pago.aplicado sale una sola vez, incluso al confirmar")
    void pagaConTarjeta() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-1", null, null);

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(respuesta.json().get("urlPago").isNull()).isTrue();
        assertThat(respuesta.json().get("numeroCuota").asInt()).isEqualTo(1);
        assertThat(respuesta.texto()).contains("\"valor\":936496.68");
        String intentoId = respuesta.json().get("intentoId").asString();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        assertThat(jdbc.queryForObject("SELECT metodo_pago FROM intentos_pago WHERE id = ?::uuid", String.class,
                intentoId)).isEqualTo("TARJETA_GUARDADA");
        assertThat(jdbc.queryForObject("SELECT transaccion_id FROM intentos_pago WHERE id = ?::uuid", String.class,
                intentoId)).isEqualTo("ch-1");
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);

        // La solicitud al cobro llevó la referencia, la tarjeta, la sesión y la URL de retorno.
        TarjetasPasarelaPort.SolicitudCobroConTarjeta solicitud = falsas.cobros.get(falsas.cobros.size() - 1);
        assertThat(solicitud.referencia().toString()).isEqualTo(intentoId);
        assertThat(solicitud.tarjetaId()).isEqualTo(tarjetaId);
        assertThat(solicitud.deviceSessionId()).isEqualTo(SESION);
        assertThat(solicitud.urlRetorno()).isEqualTo("http://sitio.prueba/creditos/pagos/" + intentoId);

        // Confirmar con el endpoint de siempre: la misma respuesta y ningún pago más.
        Respuesta confirmada = enviar("POST", "/api/creditos/pagos/intentos/" + intentoId + "/confirmacion", token, null);
        assertThat(confirmada.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("dos peticiones simultáneas: la segunda confirma el intento y responde 200 PENDIENTE, se cobra una sola vez y pago.aplicado sale una vez")
    void peticionesSimultaneas() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        int cobrosAntes = falsas.cantidadDeCobros();
        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-c", null, null);
        CountDownLatch soltar = new CountDownLatch(1);
        falsas.soltar = soltar;

        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            // La primera queda dentro del cobro; mientras tanto llega la segunda.
            Future<Respuesta> primera = hilos.submit(() -> pagarConTarjeta(creditoId, 1, token, tarjetaId));
            assertThat(falsas.llego.await(30, TimeUnit.SECONDS)).isTrue();
            Respuesta segunda = pagarConTarjeta(creditoId, 1, token, tarjetaId);
            soltar.countDown();

            // El intento ya tiene su cobro provisional: la segunda lo confirma con Openpay (que aún no ve el cobro) y
            // responde que se está confirmando, sin crear un segundo cobro.
            assertThat(segunda.estado()).as(segunda.texto()).isEqualTo(200);
            assertThat(segunda.json().get("estado").asString()).isEqualTo("PENDIENTE");
            assertThat(segunda.json().get("urlPago").isNull()).isTrue();
            assertThat(segunda.json().get("motivo").asString()).contains("Estamos confirmando el pago con Openpay");
            Respuesta ganadora = primera.get(30, TimeUnit.SECONDS);
            assertThat(ganadora.estado()).as(ganadora.texto()).isEqualTo(200);
            assertThat(ganadora.json().get("estado").asString()).isEqualTo("APROBADO");
        } finally {
            soltar.countDown();
            hilos.shutdownNow();
        }

        assertThat(falsas.cantidadDeCobros() - cobrosAntes).isEqualTo(1);
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT estado FROM intentos_pago WHERE credito_id = ?", String.class, creditoId))
                .containsExactly("APROBADO");
    }

    @Test
    @DisplayName("cobro incierto: 200 PENDIENTE sin URL, el intento queda PENDIENTE y el reconciliador lo aprueba una sola vez")
    void elReconciliadorResuelveUnCobroIncierto() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        falsas.siguiente = resultado(Resultado.INCIERTO, null, null, null);

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(respuesta.json().get("urlPago").isNull()).isTrue();
        assertThat(respuesta.json().get("motivo").asString()).contains("Estamos confirmando el pago con Openpay");
        String intentoId = respuesta.json().get("intentoId").asString();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT transaccion_id FROM intentos_pago WHERE id = ?::uuid", String.class,
                intentoId)).isEqualTo("por-confirmar-" + intentoId);

        // Openpay sí había cobrado. El reconciliador (que solo mira intentos de más de 2 minutos) lo encuentra.
        pagina.responder(intentoId, EstadoCobro.APROBADO, null);
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '10 minutes' WHERE id = ?::uuid",
                intentoId);
        ReconciliarPagosEnLineaUseCase.Resumen resumen = reconciliador.reconciliar();

        assertThat(resumen.cambiados()).isGreaterThanOrEqualTo(1);
        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        // Una pasada más no aplica nada de nuevo.
        reconciliador.reconciliar();
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    /** Un intento como el que deja un proceso que murió justo después de que Openpay cobró: con el cobro provisional. */
    private String intentoSinRespuesta(UUID creditoId, String cliente) {
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(),
                new CreditoId(creditoId), new ClienteId(cliente), 1, new Dinero(new BigDecimal("936496.68")),
                "falsa", MetodoPagoIntento.TARJETA_GUARDADA, Instant.now());
        intento.registrarCobroDeTarjeta("por-confirmar-" + intento.id(), null, Instant.now());
        repositorioDeIntentos.guardar(intento);
        return intento.id().toString();
    }

    @Test
    @DisplayName("el proceso murió tras el cobro: el intento tiene su cobro provisional y, si Openpay lo completó, el reconciliador lo aprueba una sola vez")
    void caidaTrasElCobroConCobroCompletado() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String intentoId = intentoSinRespuesta(creditoId, cliente);
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");

        pagina.responder(intentoId, EstadoCobro.APROBADO, null);
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '10 minutes' WHERE id = ?::uuid",
                intentoId);
        reconciliador.reconciliar();

        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        reconciliador.reconciliar();
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("el proceso murió y Openpay no ve ningún cobro: sigue en marcha dentro de la vigencia y se rechaza con el motivo de vencido después")
    void caidaSinCobroEnOpenpay() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String intentoId = intentoSinRespuesta(creditoId, cliente);

        // Dentro de la vigencia (60 minutos): el reconciliador lo revisa y lo deja como estaba.
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '10 minutes' WHERE id = ?::uuid",
                intentoId);
        reconciliador.reconciliar();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();

        // Pasada la vigencia: se rechaza y la cuota se puede pagar otra vez.
        jdbc.update("UPDATE intentos_pago SET creado_en = creado_en - interval '90 minutes' WHERE id = ?::uuid",
                intentoId);
        reconciliador.reconciliar();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("RECHAZADO");
        assertThat(jdbc.queryForObject("SELECT motivo FROM intentos_pago WHERE id = ?::uuid", String.class, intentoId))
                .isEqualTo("El intento de pago venció sin completarse. Inicie un nuevo pago.");
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();
    }

    @Test
    @DisplayName("la confirmación aprueba el intento mientras el cobro está en vuelo: la petición no lo pisa, la cuota se paga una vez y la respuesta es APROBADO")
    void laConfirmacionGanaLaCarrera() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-carrera", null, null);
        // Mientras Openpay "cobra", Openpay ya muestra el cobro completado y el cliente confirma por su cuenta.
        falsas.durante = solicitud -> {
            String id = solicitud.referencia().toString();
            pagina.responder(id, EstadoCobro.APROBADO, null);
            try {
                Respuesta confirmada = enviar("POST", "/api/creditos/pagos/intentos/" + id + "/confirmacion", token,
                        null);
                assertThat(confirmada.json().get("estado").asString()).isEqualTo("APROBADO");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
        String intentoId = respuesta.json().get("intentoId").asString();
        assertThat(estadoDelIntento(intentoId)).isEqualTo("APROBADO");
        // La confirmación ganó: el cobro registrado es el provisional y la petición no lo reemplazó.
        assertThat(jdbc.queryForObject("SELECT transaccion_id FROM intentos_pago WHERE id = ?::uuid", String.class,
                intentoId)).isEqualTo("por-confirmar-" + intentoId);
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("3D Secure: 200 PENDIENTE con la URL; al volver, la confirmación aprueba el intento y aplica el pago")
    void tresDSecure() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        falsas.siguiente = resultado(Resultado.EN_CURSO, "ch-3ds", "https://banco.prueba/3ds", null);

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(respuesta.json().get("urlPago").asString()).isEqualTo("https://banco.prueba/3ds");
        String intentoId = respuesta.json().get("intentoId").asString();
        assertThat(eventosPagoAplicado(creditoId)).isZero();

        pagina.responder(intentoId, EstadoCobro.APROBADO, null);
        Respuesta confirmada = enviar("POST", "/api/creditos/pagos/intentos/" + intentoId + "/confirmacion", token, null);

        assertThat(confirmada.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("rechazo del banco: 200 RECHAZADO con el motivo, la cuota sigue sin pagar y se puede reintentar")
    void rechazoYReintento() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        falsas.siguiente = resultado(Resultado.RECHAZADO, null, null, "La tarjeta no tiene fondos suficientes.");

        Respuesta rechazada = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(rechazada.estado()).as(rechazada.texto()).isEqualTo(200);
        assertThat(rechazada.json().get("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(rechazada.json().get("motivo").asString()).isEqualTo("La tarjeta no tiene fondos suficientes.");
        assertThat(rechazada.json().get("urlPago").isNull()).isTrue();
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PENDIENTE");
        assertThat(eventosPagoAplicado(creditoId)).isZero();

        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-ok", null, null);
        Respuesta reintento = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(reintento.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(jdbc.queryForList("SELECT estado FROM intentos_pago WHERE credito_id = ? ORDER BY creado_en",
                String.class, creditoId)).containsExactly("RECHAZADO", "APROBADO");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("con una página de pago abierta, la tarjeta paga: se cierra la página, 200 APROBADO, un solo cobro y un pago.aplicado")
    void paginaAbiertaSeCierra() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        Respuesta iniciada = enviar("POST", "/api/creditos/" + creditoId + "/cuotas/1/pago-en-linea", token, null);
        assertThat(iniciada.estado()).as(iniciada.texto()).isEqualTo(200);
        String intentoDeLaPagina = iniciada.json().get("intentoId").asString();
        int cobrosAntes = falsas.cantidadDeCobros();
        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-pagina", null, null);

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(200);
        assertThat(respuesta.json().get("estado").asString()).isEqualTo("APROBADO");
        assertThat(respuesta.json().get("intentoId").asString()).isNotEqualTo(intentoDeLaPagina);
        assertThat(estadoDelIntento(intentoDeLaPagina)).isEqualTo("RECHAZADO");
        assertThat(jdbc.queryForObject("SELECT motivo FROM intentos_pago WHERE id = ?::uuid", String.class,
                intentoDeLaPagina))
                .isEqualTo("La página de pago se cerró porque eligió pagar con una tarjeta guardada.");
        assertThat(falsas.cantidadDeCobros() - cobrosAntes).isEqualTo(1);
        assertThat(estadoDeLaCuota(creditoId, token)).isEqualTo("PAGADA");
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("otra petición paga la cuota mientras se cierra la página: 409 CUOTA_YA_PAGADA y se cobra una sola vez")
    void otraPeticionPagaMientrasSeCierraLaPagina() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        assertThat(enviar("POST", "/api/creditos/" + creditoId + "/cuotas/1/pago-en-linea", token, null).estado())
                .isEqualTo(200);
        int cobrosAntes = falsas.cantidadDeCobros();
        falsas.siguiente = resultado(Resultado.COMPLETADO, "ch-carrera", null, null);
        // Mientras la primera petición espera a que Openpay cierre la página, otra pestaña hace el mismo pago de
        // principio a fin. Al volver, la primera ya leyó la cuota como pendiente: solo la segunda lectura del crédito,
        // justo antes de cobrar, le dice que otro pago ganó.
        AtomicReference<Respuesta> otraPestana = new AtomicReference<>();
        pagina.alCerrar = () -> {
            try {
                otraPestana.set(pagarConTarjeta(creditoId, 1, token, tarjetaId));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        Respuesta primera = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertThat(otraPestana.get().estado()).as(otraPestana.get().texto()).isEqualTo(200);
        assertThat(otraPestana.get().json().get("estado").asString()).isEqualTo("APROBADO");
        assertCodigo(primera, 409, "CUOTA_YA_PAGADA");
        assertThat(falsas.cantidadDeCobros() - cobrosAntes).isEqualTo(1);
        assertThat(eventosPagoAplicado(creditoId)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT estado FROM intentos_pago WHERE credito_id = ?", String.class, creditoId))
                .containsExactlyInAnyOrder("RECHAZADO", "APROBADO");
    }

    @Test
    @DisplayName("si la pasarela no permite cerrar la página: 409 PAGINA_DE_PAGO_ABIERTA con la hora, sin cobrar")
    void paginaQueNoSePuedeCerrar() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String tarjetaId = guardarTarjeta(token);
        assertThat(enviar("POST", "/api/creditos/" + creditoId + "/cuotas/1/pago-en-linea", token, null).estado())
                .isEqualTo(200);
        int cobrosAntes = falsas.cantidadDeCobros();
        pagina.negarCierre = true;

        Respuesta respuesta = pagarConTarjeta(creditoId, 1, token, tarjetaId);

        assertCodigo(respuesta, 409, "PAGINA_DE_PAGO_ABIERTA");
        assertThat(respuesta.json().get("mensaje").asString())
                .startsWith("Openpay no permitió cerrar la página de pago que esta cuota tiene abierta. Elija «Otro "
                        + "medio de pago» para terminar el pago allí, o intente de nuevo después del ");
        assertThat(falsas.cantidadDeCobros()).isEqualTo(cobrosAntes);
    }

    @Test
    @DisplayName("tarjeta inexistente o de otro cliente: 404 TARJETA_NO_ENCONTRADA; crédito ajeno: 404; sin tarjetas: 404")
    void aislamiento() throws Exception {
        String dueno = clienteUnico("PCT");
        String tokenDueno = tokenCliente(dueno);
        UUID creditoId = crearCredito(dueno);
        String tarjetaDelDueno = guardarTarjeta(tokenDueno);
        String otro = clienteUnico("PCT");
        String tokenOtro = tokenCliente(otro);
        guardarTarjeta(tokenOtro);
        int cobrosAntes = falsas.cantidadDeCobros();

        // Una tarjeta que no existe, y la tarjeta de otro cliente.
        assertCodigo(pagarConTarjeta(creditoId, 1, tokenDueno, "noexiste"), 404, "TARJETA_NO_ENCONTRADA");
        UUID creditoDelOtro = crearCredito(otro);
        assertCodigo(pagarConTarjeta(creditoDelOtro, 1, tokenOtro, tarjetaDelDueno), 404, "TARJETA_NO_ENCONTRADA");
        // El crédito de otro cliente.
        assertCodigo(pagarConTarjeta(creditoId, 1, tokenOtro, tarjetaDelDueno), 404, "CREDITO_NO_ENCONTRADO");
        // Un cliente que nunca guardó una tarjeta.
        String sinTarjetas = clienteUnico("PCT");
        UUID creditoSinTarjetas = crearCredito(sinTarjetas);
        assertCodigo(pagarConTarjeta(creditoSinTarjetas, 1, tokenCliente(sinTarjetas), tarjetaDelDueno), 404,
                "TARJETA_NO_ENCONTRADA");

        assertThat(falsas.cantidadDeCobros()).isEqualTo(cobrosAntes);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id IN (?, ?, ?)",
                Integer.class, creditoId, creditoDelOtro, creditoSinTarjetas)).isZero();
    }

    @Test
    @DisplayName("400 por formato (tarjetaId o sesión inválidos) sin tocar nada; el analista recibe 403")
    void formatoYSeguridad() throws Exception {
        String cliente = clienteUnico("PCT");
        String token = tokenCliente(cliente);
        UUID creditoId = crearCredito(cliente);
        String ruta = "/api/creditos/" + creditoId + "/cuotas/1/pago-con-tarjeta";
        int cobrosAntes = falsas.cantidadDeCobros();

        assertThat(enviarJson("POST", ruta, token, "{\"tarjetaId\":\"ABC\",\"deviceSessionId\":\"s1\"}").estado())
                .isEqualTo(400);
        assertThat(enviarJson("POST", ruta, token, "{\"tarjetaId\":\"abc\",\"deviceSessionId\":\"s 1\"}").estado())
                .isEqualTo(400);
        assertThat(enviarJson("POST", ruta, token, "{\"tarjetaId\":\"abc\"}").estado()).isEqualTo(400);
        assertThat(enviarJson("POST", ruta, new TokensDePrueba(jwt.secret()).analista(),
                "{\"tarjetaId\":\"abc\",\"deviceSessionId\":\"s1\"}").estado()).isEqualTo(403);

        assertThat(falsas.cantidadDeCobros()).isEqualTo(cobrosAntes);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id = ?", Integer.class,
                creditoId)).isZero();
    }
}
