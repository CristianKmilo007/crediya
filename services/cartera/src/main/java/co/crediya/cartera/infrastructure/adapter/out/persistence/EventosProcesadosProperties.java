package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración tipada de la limpieza de {@code eventos_procesados} (prefijo {@code crediya.eventos-procesados}).
 *
 * @param retencion           cuánto tiempo se conserva el registro de un evento ya procesado antes de borrarlo
 * @param intervaloLimpiezaMs pausa entre ciclos de la limpieza, en milisegundos
 */
@ConfigurationProperties(prefix = "crediya.eventos-procesados")
public record EventosProcesadosProperties(
        @DefaultValue("30d") Duration retencion,
        @DefaultValue("3600000") long intervaloLimpiezaMs) {
}
