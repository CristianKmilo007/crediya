package co.crediya.solicitudes.infrastructure.config;

import co.crediya.solicitudes.infrastructure.adapter.in.web.ApiExceptionHandler;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Configuración compartida por las pruebas de la capa web ({@code @WebMvcTest}).
 *
 * <p>Una prueba "de rebanada" ("slice") levanta solo la parte web de Spring: controladores, filtros y
 * conversores JSON, sin base de datos ni RabbitMQ. Las configuraciones propias no se cargan solas, así que
 * esta clase importa las de seguridad, el manejador de errores y las propiedades JWT para que las pruebas
 * ejerciten el mismo filtrado y los mismos cuerpos de error que la aplicación real.
 *
 * <p>Está en el paquete {@code infrastructure.config} porque esas clases son privadas del paquete.
 */
@TestConfiguration
@Import({SecurityConfig.class, JwtConfig.class, ManejadoresSeguridad.class, ApiExceptionHandler.class})
@EnableConfigurationProperties({JwtProperties.class, SimulacionProperties.class})
public class ConfiguracionWebDePrueba {

    /**
     * Redis falso para el límite de peticiones (WebConfig registra el interceptor en toda prueba web).
     * Por defecto el contador devuelve 0, es decir, "ninguna petición previa": todo pasa. Las pruebas que
     * quieran simular un exceso pueden reprogramar {@code increment}.
     */
    @org.springframework.context.annotation.Bean
    @SuppressWarnings("unchecked")
    org.springframework.data.redis.core.StringRedisTemplate redis() {
        var plantilla = org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        var operaciones = org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class);
        org.mockito.Mockito.when(plantilla.opsForValue()).thenReturn(operaciones);
        return plantilla;
    }

    /** El reloj real vive en UseCaseConfig, que una prueba web no carga; el emisor de tokens lo necesita. */
    @org.springframework.context.annotation.Bean
    java.time.Clock reloj() {
        return java.time.Clock.systemUTC();
    }
}
