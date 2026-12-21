package co.crediya.cartera.infrastructure.config;

import co.crediya.cartera.infrastructure.adapter.in.web.ApiExceptionHandler;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Configuración compartida por las pruebas de la capa web ({@code @WebMvcTest}).
 *
 * <p>Una prueba "de rebanada" ("slice") levanta solo la parte web de Spring: controladores, filtros y
 * conversores JSON, sin base de datos ni RabbitMQ. Las configuraciones propias no se cargan solas, así que
 * esta clase importa las de seguridad, el manejador de errores y las propiedades JWT y de pagos para que las pruebas
 * ejerciten el mismo filtrado y los mismos cuerpos de error que la aplicación real.
 *
 * <p>Está en el paquete {@code infrastructure.config} porque esas clases son privadas del paquete.
 */
@TestConfiguration
@Import({SecurityConfig.class, JwtConfig.class, ManejadoresSeguridad.class, ApiExceptionHandler.class})
@EnableConfigurationProperties({JwtProperties.class, PagosProperties.class})
public class ConfiguracionWebDePrueba {
}
