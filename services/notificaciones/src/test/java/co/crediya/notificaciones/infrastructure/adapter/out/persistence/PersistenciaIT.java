package co.crediya.notificaciones.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.notificaciones.IntegracionBase;
import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Dinero;
import co.crediya.notificaciones.domain.Notificacion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integración del adaptador de persistencia con PostgreSQL real (Testcontainers): migración, idempotencia por
 * {@code evento_id}, confirmación inmediata y consulta ordenada y acotada. Se ejecuta con {@code ./mvnw verify}.
 */
class PersistenciaIT extends IntegracionBase {

    @Autowired
    NotificacionRepositoryPort repositorio;

    private static Notificacion desembolso(UUID eventoId, String clienteId, Instant ocurridoEn) {
        return Notificacion.creditoDesembolsado(eventoId, ocurridoEn, new ClienteId(clienteId),
                new Dinero(new BigDecimal("1000000")));
    }

    private int filasDelEvento(UUID eventoId) {
        return jdbc.queryForObject("SELECT count(*) FROM notificaciones WHERE evento_id = ?", Integer.class, eventoId);
    }

    @Test
    @DisplayName("la migración crea la tabla, la restricción UNIQUE de evento_id y el índice de la consulta")
    void migracion() {
        List<String> tablas = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);
        List<String> indices = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename = 'notificaciones'", String.class);

        assertThat(tablas).contains("notificaciones", "flyway_schema_history").doesNotContain("eventos_procesados");
        assertThat(indices).contains("uq_notificaciones_evento", "ix_notificaciones_cliente_ocurrido");
    }

    @Test
    @DisplayName("guardarSiNueva inserta la primera vez y devuelve false con el mismo eventoId, sin duplicar la fila")
    void idempotencia() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("P1");

        boolean primera = repositorio.guardarSiNueva(desembolso(eventoId, cliente, Instant.parse("2026-12-17T10:00:00Z")));
        boolean segunda = repositorio.guardarSiNueva(desembolso(eventoId, cliente, Instant.parse("2026-12-17T10:00:00Z")));

        assertThat(primera).isTrue();
        assertThat(segunda).isFalse();
        assertThat(filasDelEvento(eventoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("la escritura ya está confirmada cuando guardarSiNueva vuelve (se ve desde otra conexión)")
    void confirmadaAlVolver() {
        UUID eventoId = UUID.randomUUID();

        repositorio.guardarSiNueva(desembolso(eventoId, clienteUnico("P2"), Instant.now()));

        // jdbc usa otra conexión del pool y no hay transacción abierta en la prueba: solo ve filas confirmadas.
        assertThat(filasDelEvento(eventoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("dos entregas simultáneas del mismo evento insertan una sola fila (exactamente un true)")
    void entregasSimultaneas() throws Exception {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("P3");
        int hilos = 8;
        CountDownLatch salida = new CountDownLatch(1);
        AtomicInteger insertadas = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(hilos)) {
            List<Future<?>> tareas = new java.util.ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                tareas.add(pool.submit(() -> {
                    salida.await();
                    if (repositorio.guardarSiNueva(desembolso(eventoId, cliente, Instant.now()))) {
                        insertadas.incrementAndGet();
                    }
                    return null;
                }));
            }
            salida.countDown();
            for (Future<?> tarea : tareas) {
                tarea.get();
            }
        }

        assertThat(insertadas.get()).isEqualTo(1);
        assertThat(filasDelEvento(eventoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("el texto, el tipo y la fecha del hecho se guardan y se leen de vuelta sin cambios")
    void ida_y_vuelta() {
        String cliente = clienteUnico("P4");
        Notificacion original = Notificacion.solicitudRechazada(UUID.randomUUID(),
                Instant.parse("2026-12-17T10:15:30Z"), new ClienteId(cliente), "Ingresos insuficientes");

        repositorio.guardarSiNueva(original);
        List<Notificacion> leidas = repositorio.masRecientesDe(new ClienteId(cliente), 10);

        assertThat(leidas).containsExactly(original);
    }

    @Test
    @DisplayName("masRecientesDe devuelve solo las del cliente, la más reciente primero y como máximo el límite")
    void consulta() {
        String cliente = clienteUnico("P5");
        String otro = clienteUnico("P5o");
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 0; i < 105; i++) {
            insertarNotificacion(cliente, "PAGO_APLICADO", "pago " + i, base.plusSeconds(i));
        }
        insertarNotificacion(otro, "PAGO_APLICADO", "de otro cliente", base.plusSeconds(1000));

        List<Notificacion> primeras = repositorio.masRecientesDe(new ClienteId(cliente), 100);

        assertThat(primeras).hasSize(100);
        assertThat(primeras).allMatch(n -> n.clienteId().valor().equals(cliente));
        assertThat(primeras.get(0).mensaje()).isEqualTo("pago 104");
        assertThat(primeras.get(99).mensaje()).isEqualTo("pago 5");
        assertThat(primeras).extracting(Notificacion::ocurridoEn).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }
}
