package co.crediya.solicitudes.infrastructure.config;

import co.crediya.solicitudes.infrastructure.adapter.in.web.LimiteSimulacionInterceptor;
import java.time.Clock;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Configuración de Spring MVC: registra el límite de peticiones solo en la ruta de simulación pública.
 * ({@code WebMvcConfigurer} es el punto de extensión para añadir interceptores, conversores, etc.;
 * equivale a {@code app.useGlobalGuards()} / {@code consumer.apply(...).forRoutes(...)} en NestJS.)
 */
@Configuration
class WebConfig implements WebMvcConfigurer {

    private final StringRedisTemplate redis;
    private final SimulacionProperties propiedades;
    private final Clock reloj;
    private final JsonMapper json;

    WebConfig(StringRedisTemplate redis, SimulacionProperties propiedades, Clock reloj, JsonMapper json) {
        this.redis = redis;
        this.propiedades = propiedades;
        this.reloj = reloj;
        this.json = json;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(new LimiteSimulacionInterceptor(redis, propiedades, reloj, json))
                .addPathPatterns("/api/simulaciones");
    }
}
