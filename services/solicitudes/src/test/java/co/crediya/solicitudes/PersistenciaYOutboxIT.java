package co.crediya.solicitudes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Solicitud;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Integración con PostgreSQL y RabbitMQ reales (Testcontainers): migraciones de Flyway, adaptador
 * JPA, bandeja de salida y relay. Se ejecuta con {@code ./mvnw verify} (los *IT los corre Failsafe).
 */
class PersistenciaYOutboxIT extends IntegracionBase {

    private static final ClienteId CLIENTE = new ClienteId("CLI-IT");

    // jdbc, admin, rabbit y json vienen de IntegracionBase.
    @Autowired
    TasaVigentePort tasaVigente;
    @Autowired
    SolicitudRepositoryPort repositorio;
    @Autowired
    RadicarSolicitudUseCase radicar;
    @Autowired
    AprobarSolicitudUseCase aprobar;
    @Autowired
    RechazarSolicitudUseCase rechazar;
    @Autowired
    PublicadorEventosPort publicador;
    @Autowired
    TransactionTemplate transaccion;

    private final List<String> colasCreadas = new java.util.ArrayList<>();

    @AfterEach
    void limpiar() {
        colasCreadas.forEach(admin::deleteQueue);
        colasCreadas.clear();
    }

    @Test
    void lasMigracionesCreanLasTablasYLaTasaSemilla() {
        List<String> tablas = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

        assertThat(tablas).contains("solicitudes", "tasas", "outbox_eventos", "flyway_schema_history");
        assertThat(tasaVigente.obtener().efectivaAnualPorcentaje()).isEqualByComparingTo("24.50");
    }

    @Test
    void radicaYConsultaLasSolicitudesDelClienteLaMasRecientePrimero() {
        Solicitud primera = radicar.radicar(CLIENTE, Dinero.pesos(3_000_000), new PlazoMeses(12), Dinero.pesos(5_000_000));
        Solicitud segunda = radicar.radicar(CLIENTE, Dinero.pesos(4_000_000), new PlazoMeses(24), Dinero.pesos(5_000_000));

        List<Solicitud> mias = repositorio.buscarPorCliente(CLIENTE);

        assertThat(mias).extracting(Solicitud::id).containsSubsequence(segunda.id(), primera.id());
        assertThat(repositorio.buscarPorId(primera.id())).hasValueSatisfying(s -> {
            assertThat(s.estado()).isEqualTo(EstadoSolicitud.PENDIENTE);
            assertThat(s.monto()).isEqualTo(Dinero.pesos(3_000_000));
            assertThat(s.tasa().efectivaAnualPorcentaje()).isEqualByComparingTo("24.50");
        });
        assertThat(repositorio.buscarPorEstado(EstadoSolicitud.PENDIENTE)).extracting(Solicitud::id)
                .contains(primera.id(), segunda.id());
    }

    @Test
    void aprobarPublicaElEventoEnRabbitMqConElMessageIdDelEventoId() {
        Queue cola = prepararCola("it.persistencia.aprobada", "solicitud.aprobada");
        Solicitud solicitud = radicar.radicar(CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12), Dinero.pesos(4_000_000));

        aprobar.aprobar(solicitud.id());

        Message mensaje = esperarMensaje(cola);
        JsonNode sobre = json.readTree(new String(mensaje.getBody(), java.nio.charset.StandardCharsets.UTF_8));
        assertThat(mensaje.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(mensaje.getMessageProperties().getMessageId()).isEqualTo(sobre.get("eventoId").asString());
        assertThat(sobre.get("tipo").asString()).isEqualTo("solicitud.aprobada");
        assertThat(sobre.get("ocurridoEn").asString()).endsWith("Z");
        JsonNode datos = sobre.get("datos");
        assertThat(datos.get("solicitudId").asString()).isEqualTo(solicitud.id().toString());
        assertThat(datos.get("clienteId").asString()).isEqualTo("CLI-IT");
        assertThat(datos.get("plazoMeses").asInt()).isEqualTo(12);
        assertThat(datos.get("monto").decimalValue()).isEqualByComparingTo("10000000.00");
        assertThat(datos.get("cuotaMensual").decimalValue()).isEqualByComparingTo("936496.68");
        assertThat(datos.get("tasaEfectivaAnual").decimalValue()).isEqualByComparingTo("24.50");
        // Los montos viajan con dos decimales exactos en el texto JSON.
        assertThat(new String(mensaje.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"monto\":10000000.00", "\"cuotaMensual\":936496.68", "\"tasaEfectivaAnual\":24.50");

        // El relay marcó la fila como publicada.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM outbox_eventos WHERE id = ?::uuid AND publicado_en IS NOT NULL",
                Integer.class, sobre.get("eventoId").asString())).isEqualTo(1));
    }

    @Test
    void rechazarPublicaElEventoConElMotivo() {
        Queue cola = prepararCola("it.persistencia.rechazada", "solicitud.rechazada");
        Solicitud solicitud = radicar.radicar(CLIENTE, Dinero.pesos(2_000_000), new PlazoMeses(6), Dinero.pesos(5_000_000));

        rechazar.rechazar(solicitud.id(), "Documentos incompletos");

        JsonNode sobre = json.readTree(new String(esperarMensaje(cola).getBody(), java.nio.charset.StandardCharsets.UTF_8));
        assertThat(sobre.get("tipo").asString()).isEqualTo("solicitud.rechazada");
        assertThat(sobre.get("datos").get("motivo").asString()).isEqualTo("Documentos incompletos");
        assertThat(sobre.get("datos").get("solicitudId").asString()).isEqualTo(solicitud.id().toString());
    }

    @Test
    void siNoHayColaEnlazadaElEventoQuedaPendienteYSePublicaCuandoApareceLaCola() {
        Solicitud solicitud = radicar.radicar(CLIENTE, Dinero.pesos(2_500_000), new PlazoMeses(12), Dinero.pesos(5_000_000));
        // Ninguna cola recibe solicitud.rechazada todavía (las de otras pruebas se eliminan al final).
        TopicExchange exchange = new TopicExchange("crediya.eventos", true, false);
        admin.declareExchange(exchange);

        rechazar.rechazar(solicitud.id(), "Sin cola");
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE publicado_en IS NULL AND datos LIKE ?",
                        Integer.class, "%" + solicitud.id() + "%")).isEqualTo(1));

        Queue cola = prepararCola("it.persistencia.tardia", "solicitud.rechazada");

        AtomicReference<Message> recibido = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            Message m = rabbit.receive(cola.getName());
            if (m != null && new String(m.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains(solicitud.id().toString())) {
                recibido.set(m);
                return true;
            }
            return false;
        });
        assertThat(recibido.get()).isNotNull();
    }

    @Test
    void elBloqueoOptimistaImpideGuardarSobreUnaVersionDesactualizada() {
        Solicitud solicitud = radicar.radicar(CLIENTE, Dinero.pesos(2_000_000), new PlazoMeses(12), Dinero.pesos(5_000_000));

        // Dentro de una transaccion: se lee la solicitud (version 0), "otro proceso" sube la version
        // con un UPDATE directo y despues se intenta guardar el cambio con la version vieja.
        assertThatThrownBy(() -> transaccion.executeWithoutResult(estado -> {
            Solicitud copia = repositorio.buscarPorId(solicitud.id()).orElseThrow();
            jdbc.update("UPDATE solicitudes SET version = version + 1 WHERE id = ?::uuid", solicitud.id().toString());
            copia.rechazar("Cambio concurrente", java.time.Instant.now());
            repositorio.guardar(copia);
        })).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
    }

    @Test
    void siLaTransaccionFallaLaSolicitudYElEventoDeLaBandejaSeRevierteJuntos() {
        Solicitud solicitud = radicar.radicar(CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12), Dinero.pesos(4_000_000));

        // Mismo trabajo que el caso de uso de aprobar (cambiar el estado, guardar y escribir el evento en la bandeja),
        // pero la transacción termina con un error: nada de lo anterior debe quedar guardado.
        assertThatThrownBy(() -> transaccion.executeWithoutResult(estado -> {
            Solicitud copia = repositorio.buscarPorId(solicitud.id()).orElseThrow();
            copia.aprobar(java.time.Instant.now());
            repositorio.guardar(copia);
            publicador.publicar(copia.extraerEventos());
            throw new IllegalStateException("fallo después de escribir la bandeja");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(repositorio.buscarPorId(solicitud.id())).hasValueSatisfying(s ->
                assertThat(s.estado()).isEqualTo(EstadoSolicitud.PENDIENTE));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE datos LIKE ?", Integer.class,
                "%" + solicitud.id() + "%")).isZero();
    }

    @Test
    void elAdaptadorDeLaBandejaSeNiegaAEscribirFueraDeUnaTransaccion() {
        Solicitud solicitud = Solicitud.radicar(co.crediya.solicitudes.domain.SolicitudId.nuevo(), CLIENTE,
                Dinero.pesos(10_000_000), new PlazoMeses(12), Dinero.pesos(4_000_000),
                tasaVigente.obtener(), java.time.Instant.now());
        solicitud.aprobar(java.time.Instant.now());

        // Propagation.MANDATORY: sin transacción abierta falla en lugar de guardar el evento por separado.
        assertThatThrownBy(() -> publicador.publicar(solicitud.extraerEventos()))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE datos LIKE ?", Integer.class,
                "%" + solicitud.id() + "%")).isZero();
    }

    private Queue prepararCola(String nombre, String patron) {
        TopicExchange exchange = new TopicExchange("crediya.eventos", true, false);
        admin.declareExchange(exchange);
        // RabbitMQ 4 rechaza las colas no durables y no exclusivas ("transient_nonexcl_queues"):
        // las colas de prueba son durables y se eliminan en limpiar().
        Queue cola = new Queue(nombre, true, false, false);
        colasCreadas.add(nombre);
        admin.declareQueue(cola);
        Binding enlace = BindingBuilder.bind(cola).to(exchange).with(patron);
        admin.declareBinding(enlace);
        return cola;
    }

    private Message esperarMensaje(Queue cola) {
        AtomicReference<Message> recibido = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            Message m = rabbit.receive(cola.getName());
            recibido.set(m);
            return m != null;
        });
        return recibido.get();
    }
}
