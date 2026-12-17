package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import co.crediya.solicitudes.IntegracionBase;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integración del relay de la bandeja de salida contra PostgreSQL y RabbitMQ reales: los eventos sin destino no
 * deben dejar sin publicar a los eventos nuevos (inanición), y la limpieza solo borra lo publicado hace mucho.
 *
 * <p>Está en el mismo paquete que {@code OutboxLimpieza} para poder invocar su método de paquete directamente
 * (esperar a la ejecución programada tardaría un minuto).
 */
class OutboxRelayIT extends IntegracionBase {

    private static final String TIPO_SIN_DESTINO = "prueba.sin-destino";

    @Autowired
    OutboxLimpieza limpieza;

    @AfterEach
    void limpiarFilas() {
        jdbc.update("DELETE FROM outbox_eventos WHERE tipo = ? OR tipo LIKE 'prueba.limpieza.%'", TIPO_SIN_DESTINO);
    }

    private void insertar(UUID id, String tipo, String instanteOcurrido, String datos, String publicadoEn) {
        jdbc.update("INSERT INTO outbox_eventos (id, tipo, ocurrido_en, datos, publicado_en) "
                + "VALUES (?, ?, ?::timestamptz, ?, ?::timestamptz)", id, tipo, instanteOcurrido, datos, publicadoEn);
    }

    @Test
    @DisplayName("60 eventos sin destino (más viejos que el lote de 50) no impiden publicar un evento más nuevo con destino")
    void sinInanicion() {
        Queue cola = colaEnlazada("it.aprobada", "solicitud.aprobada");
        for (int i = 0; i < 60; i++) {
            insertar(UUID.randomUUID(), TIPO_SIN_DESTINO, "2020-01-01T00:00:00Z", "{\"n\":" + i + "}", null);
        }
        UUID nuevo = UUID.randomUUID();
        insertar(nuevo, "solicitud.aprobada", "2020-01-02T00:00:00Z", "{\"monto\":291234.50}", null);

        // Primer ciclo: 50 filas sin destino fallan y esperan; el segundo ciclo ya no las ve y llega al evento nuevo.
        Message mensaje = esperarMensaje(cola.getName(), nuevo.toString());

        assertThat(leer(mensaje).get("tipo").asString()).isEqualTo("solicitud.aprobada");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM outbox_eventos WHERE id = ? AND publicado_en IS NOT NULL", Integer.class, nuevo))
                .isEqualTo(1));
        // Las filas sin destino siguen pendientes, con intentos contados y una espera programada hacia adelante.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE tipo = ? AND publicado_en IS NULL "
                + "AND intentos >= 1 AND proximo_intento > now()", Integer.class, TIPO_SIN_DESTINO)).isGreaterThan(0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE tipo = ? AND publicado_en IS NOT NULL",
                Integer.class, TIPO_SIN_DESTINO)).isZero();
    }

    @Test
    @DisplayName("limpieza: borra lo publicado hace más de 7 días y conserva lo reciente y lo pendiente")
    void limpiezaDePublicados() {
        UUID viejo = UUID.randomUUID();
        UUID reciente = UUID.randomUUID();
        UUID pendienteViejo = UUID.randomUUID();
        insertar(viejo, "prueba.limpieza.viejo", "2020-01-01T00:00:00Z", "{}", "2020-01-01T00:00:01Z");
        insertar(reciente, "prueba.limpieza.reciente", "2020-01-01T00:00:00Z", "{}",
                Instant.now().minus(Duration.ofDays(1)).toString());
        insertar(pendienteViejo, "prueba.limpieza.pendiente", "2020-01-01T00:00:00Z", "{}", null);

        limpieza.purgarPublicados();

        assertThat(existe(viejo)).isFalse();
        assertThat(existe(reciente)).isTrue();
        assertThat(existe(pendienteViejo)).isTrue();
    }

    private boolean existe(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE id = ?", Integer.class, id) == 1;
    }
}
