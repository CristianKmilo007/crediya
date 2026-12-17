package co.crediya.solicitudes.infrastructure.adapter.out.cache;

import co.crediya.solicitudes.infrastructure.adapter.out.persistence.TasaJpaRepository;
import java.math.BigDecimal;
import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * Lee de PostgreSQL el porcentaje efectivo anual de la tasa vigente.
 *
 * <p>Es un componente aparte de {@link TasaVigenteAdapter} porque el caché de Spring funciona con
 * proxies: solo se aplica cuando OTRO bean llama al método. Si el adaptador llamara a un método suyo
 * anotado con {@code @Cacheable}, la llamada no pasaría por el proxy y el caché se ignoraría.
 */
@Component
class TasaVigenteLector {

    private final TasaJpaRepository repositorio;
    private final Clock reloj;

    TasaVigenteLector(TasaJpaRepository repositorio, Clock reloj) {
        this.repositorio = repositorio;
        this.reloj = reloj;
    }

    BigDecimal porcentajeEfectivoAnual() {
        return repositorio.findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(reloj.instant())
                .orElseThrow(() -> new IllegalStateException("No hay ninguna tasa de interés vigente en la tabla tasas"))
                .tasaEfectivaAnual();
    }
}
