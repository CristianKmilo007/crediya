package co.crediya.solicitudes.infrastructure.adapter.out.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.crediya.solicitudes.infrastructure.adapter.out.persistence.TasaEntity;
import co.crediya.solicitudes.infrastructure.adapter.out.persistence.TasaJpaRepository;
import co.crediya.solicitudes.infrastructure.config.CacheConfig;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.cache.support.AbstractValueAdaptingCache;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Pruebas del caché de la tasa vigente sin Redis real: se comprueba la lógica de {@code @Cacheable} con un
 * caché en memoria y la resiliencia con un caché que siempre falla (como Redis caído).
 * (La prueba con Redis real está en las pruebas de integración *IT.)
 */
class TasaVigenteCacheTest {

    private final TasaJpaRepository repositorio = mock(TasaJpaRepository.class);

    private TasaEntity tasa(String porcentaje) throws Exception {
        var constructor = TasaEntity.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        TasaEntity entidad = constructor.newInstance();
        var campo = TasaEntity.class.getDeclaredField("tasaEfectivaAnual");
        campo.setAccessible(true);
        campo.set(entidad, new BigDecimal(porcentaje));
        return entidad;
    }

    @Configuration
    @Import({CacheConfig.class, TasaVigenteLector.class})
    static class ConfigBase {
        @Bean
        Clock reloj() {
            return Clock.systemUTC();
        }
    }

    @Test
    @DisplayName("con caché disponible, la base de datos se consulta una sola vez")
    void usaElCache() throws Exception {
        when(repositorio.findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(any()))
                .thenReturn(Optional.of(tasa("24.50")));

        try (var contexto = contexto(new ConcurrentMapCacheManager("tasa-vigente"))) {
            TasaVigenteLector lector = contexto.getBean(TasaVigenteLector.class);

            assertThat(lector.porcentajeEfectivoAnual()).isEqualByComparingTo("24.50");
            assertThat(lector.porcentajeEfectivoAnual()).isEqualByComparingTo("24.50");
            assertThat(lector.porcentajeEfectivoAnual()).isEqualByComparingTo("24.50");
        }
        verify(repositorio, times(1)).findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(any());
    }

    @Test
    @DisplayName("con el caché caído, registra el error y responde desde la base de datos")
    void sinCacheLeeDeLaBaseDeDatos() throws Exception {
        when(repositorio.findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(any()))
                .thenReturn(Optional.of(tasa("24.50")));

        try (var contexto = contexto(new CacheManagerCaido())) {
            TasaVigenteLector lector = contexto.getBean(TasaVigenteLector.class);

            assertThat(lector.porcentajeEfectivoAnual()).isEqualByComparingTo("24.50");
            assertThat(lector.porcentajeEfectivoAnual()).isEqualByComparingTo("24.50");
        }
        // Sin caché, cada llamada va a la base de datos, pero ninguna lanza excepción.
        verify(repositorio, times(2)).findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(any());
    }

    private AnnotationConfigApplicationContext contexto(CacheManager cacheManager) {
        var contexto = new AnnotationConfigApplicationContext();
        contexto.registerBean(TasaJpaRepository.class, () -> repositorio);
        contexto.registerBean(CacheManager.class, () -> cacheManager);
        contexto.register(ConfigBase.class);
        contexto.refresh();
        return contexto;
    }

    /** Simula Redis caído: cualquier operación sobre el caché lanza una excepción. */
    static class CacheManagerCaido implements CacheManager {
        @Override
        public Cache getCache(String nombre) {
            return new CacheCaido(nombre);
        }

        @Override
        public java.util.Collection<String> getCacheNames() {
            return java.util.List.of("tasa-vigente");
        }
    }

    static class CacheCaido extends AbstractValueAdaptingCache {
        private final String nombre;

        CacheCaido(String nombre) {
            super(true);
            this.nombre = nombre;
        }

        @Override
        public String getName() {
            return nombre;
        }

        @Override
        public Object getNativeCache() {
            return this;
        }

        @Override
        protected Object lookup(Object key) {
            throw new IllegalStateException("Redis no disponible");
        }

        @Override
        public <T> T get(Object key, Callable<T> valueLoader) {
            throw new IllegalStateException("Redis no disponible");
        }

        @Override
        public void put(Object key, Object value) {
            throw new IllegalStateException("Redis no disponible");
        }

        @Override
        public void evict(Object key) {
            throw new IllegalStateException("Redis no disponible");
        }

        @Override
        public void clear() {
            throw new IllegalStateException("Redis no disponible");
        }
    }
}
