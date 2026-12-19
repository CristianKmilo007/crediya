package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Consultas de movimientos. Ambas devuelven una {@code List} (no una {@code Page}), así que Spring Data solo agrega
 * {@code LIMIT} y no ejecuta la consulta de conteo, que sería otra lectura de toda la tabla.
 *
 * <p>El {@link Pageable} que reciben lo arma {@link MovimientoQueryAdapter} con el orden
 * {@code ocurrido_en DESC, id DESC} y la página 0: solo se usa para el {@code ORDER BY ... LIMIT}, no para
 * saltar filas.
 */
interface MovimientoJpaRepository extends JpaRepository<MovimientoEntity, UUID> {

    /** Primera página: los más recientes. */
    List<MovimientoEntity> findByCreditoId(UUID creditoId, Pageable pagina);

    /** Páginas siguientes: {@code WHERE credito_id = ? AND ocurrido_en < ?}. */
    List<MovimientoEntity> findByCreditoIdAndOcurridoEnLessThan(UUID creditoId, Instant antesDe, Pageable pagina);
}
