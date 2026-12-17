package co.crediya.cartera.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.cartera.IntegracionBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integración de la limpieza de {@code eventos_procesados} con PostgreSQL real: borra los registros de más de 30 días
 * y conserva los recientes. Está en el mismo paquete que {@link EventosProcesadosLimpieza} para invocar su método de
 * paquete directamente (esperar a la ejecución programada tardaría dos minutos).
 */
class EventosProcesadosLimpiezaIT extends IntegracionBase {

    @Autowired
    EventosProcesadosLimpieza limpieza;

    private void insertar(UUID id, Instant procesadoEn) {
        jdbc.update("INSERT INTO eventos_procesados (evento_id, procesado_en) VALUES (?, ?::timestamptz)", id,
                procesadoEn.toString());
    }

    private int existe(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM eventos_procesados WHERE evento_id = ?", Integer.class, id);
    }

    @Test
    @DisplayName("borra los eventos procesados hace más de 30 días y conserva los recientes")
    void borraSoloLosAntiguos() {
        Instant ahora = Instant.now();
        UUID antiguo = UUID.randomUUID();
        UUID casiVencido = UUID.randomUUID();
        UUID reciente = UUID.randomUUID();
        insertar(antiguo, ahora.minus(31, ChronoUnit.DAYS));
        insertar(casiVencido, ahora.minus(29, ChronoUnit.DAYS));
        insertar(reciente, ahora.minus(1, ChronoUnit.HOURS));

        limpieza.purgarAntiguos();

        assertThat(existe(antiguo)).isZero();
        assertThat(existe(casiVencido)).isEqualTo(1);
        assertThat(existe(reciente)).isEqualTo(1);
        jdbc.update("DELETE FROM eventos_procesados WHERE evento_id IN (?, ?)", casiVencido, reciente);
    }
}
