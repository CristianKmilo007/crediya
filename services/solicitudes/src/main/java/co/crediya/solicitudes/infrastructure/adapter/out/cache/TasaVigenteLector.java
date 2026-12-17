package co.crediya.solicitudes.infrastructure.adapter.out.cache;

import co.crediya.solicitudes.infrastructure.adapter.out.persistence.TasaJpaRepository;
import java.math.BigDecimal;
import java.time.Clock;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

/**
 * Lee de PostgreSQL el porcentaje efectivo anual de la tasa vigente, con caché en Redis.
 *
 * <p>{@code @Cacheable("tasa-vigente")}: la primera llamada consulta la base de datos y guarda el
 * resultado en Redis (clave {@code tasa-vigente::SimpleKey []}, vida de 1 hora, ver application.yml);
 * las siguientes lo leen de Redis sin tocar PostgreSQL. La tasa cambia rara vez y se pide en cada
 * simulación, así que es un candidato ideal. Se guarda un {@link BigDecimal} (serializable) y no el objeto
 * de dominio, para no marcar el dominio con detalles de serialización.
 *
 * <p>Es un componente aparte de {@link TasaVigenteAdapter} porque el caché de Spring funciona con
 * proxies: solo se aplica cuando OTRO bean llama al método. Si el adaptador llamara a un método suyo
 * anotado con {@code @Cacheable}, la llamada no pasaría por el proxy y el caché se ignoraría.
 *
 * <p>Si Redis falla, {@code CacheConfig} registra el error y esta consulta cae a la base de datos.
 */
@Component
public class TasaVigenteLector {

    public static final String CACHE = "tasa-vigente";

    private final TasaJpaRepository repositorio;
    private final Clock reloj;

    TasaVigenteLector(TasaJpaRepository repositorio, Clock reloj) {
        this.repositorio = repositorio;
        this.reloj = reloj;
    }

    @Cacheable(CACHE)
    public BigDecimal porcentajeEfectivoAnual() {
        return repositorio.findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(reloj.instant())
                .orElseThrow(() -> new IllegalStateException("No hay ninguna tasa de interés vigente en la tabla tasas"))
                .tasaEfectivaAnual();
    }
}
