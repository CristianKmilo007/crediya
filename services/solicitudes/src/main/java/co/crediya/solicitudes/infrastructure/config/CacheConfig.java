package co.crediya.solicitudes.infrastructure.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * Activa el caché de Spring ({@code @Cacheable}) y define qué pasa cuando el caché falla.
 *
 * <p>Con {@code spring.cache.type=redis}, Spring Boot respalda el caché con Redis (ver
 * application.yml: vida de 1 hora). Esta clase añade la regla clave de resiliencia: <b>el caché es una
 * optimización, nunca una dependencia</b>. Si Redis está caído, el error se registra y la llamada
 * continúa como si no hubiera caché, o sea, leyendo de PostgreSQL. Sin este manejador, una caída de Redis
 * haría fallar toda simulación y toda radicación.
 *
 * <p>Es el equivalente a envolver las llamadas al caché de {@code @nestjs/cache-manager} en un try/catch.
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    private static final Logger LOG = LoggerFactory.getLogger(CacheConfig.class);

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
                LOG.warn("Fallo al leer el caché '{}' (se usará la base de datos): {}", cache.getName(), e.toString());
            }

            @Override
            public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
                LOG.warn("Fallo al escribir el caché '{}' (se ignora): {}", cache.getName(), e.toString());
            }

            @Override
            public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
                LOG.warn("Fallo al invalidar el caché '{}' (se ignora): {}", cache.getName(), e.toString());
            }

            @Override
            public void handleCacheClearError(RuntimeException e, Cache cache) {
                LOG.warn("Fallo al limpiar el caché '{}' (se ignora): {}", cache.getName(), e.toString());
            }
        };
    }
}
