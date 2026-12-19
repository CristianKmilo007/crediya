package co.crediya.solicitudes.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de la simulación pública (prefijo {@code crediya.simulacion}).
 *
 * @param limitePorMinuto peticiones por minuto y por IP permitidas en GET /api/simulaciones;
 *                        0 desactiva el límite (variable de entorno SIMULACION_LIMITE_POR_MINUTO)
 */
@ConfigurationProperties(prefix = "crediya.simulacion")
public record SimulacionProperties(@DefaultValue("30") int limitePorMinuto) {
}
