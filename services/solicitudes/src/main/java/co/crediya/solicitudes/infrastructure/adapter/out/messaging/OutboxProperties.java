package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración tipada del relay de la bandeja de salida (prefijo {@code crediya.outbox} en
 * application.yml). Es el equivalente a un {@code ConfigService} validado de NestJS.
 *
 * @param habilitado          permite apagar el relay y la limpieza (por ejemplo, en pruebas que no necesitan RabbitMQ)
 * @param intervaloMs         pausa entre ciclos del relay, en milisegundos
 * @param lote                máximo de eventos que se leen y publican por ciclo
 * @param esperaConfirmacion  tiempo máximo que se espera la confirmación (publisher confirm) del broker
 * @param retencion           cuánto tiempo se conservan los eventos ya publicados antes de borrarlos
 * @param intervaloLimpiezaMs pausa entre ciclos de la limpieza de eventos publicados, en milisegundos
 */
@ConfigurationProperties(prefix = "crediya.outbox")
public record OutboxProperties(
        @DefaultValue("true") boolean habilitado,
        @DefaultValue("1000") long intervaloMs,
        @DefaultValue("50") int lote,
        @DefaultValue("5s") Duration esperaConfirmacion,
        @DefaultValue("7d") Duration retencion,
        @DefaultValue("3600000") long intervaloLimpiezaMs) {
}
