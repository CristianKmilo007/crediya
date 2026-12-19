package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.application.port.out.MovimientoQueryPort;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Movimiento;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * Adaptador de consulta del historial paginado por cursor. Ver {@link MovimientoQueryPort} para el porqué de
 * keyset frente a OFFSET y su limitación con instantes iguales.
 *
 * <p>SQL resultante:
 * <pre>
 *   SELECT ... FROM movimientos WHERE credito_id = ? [AND ocurrido_en &lt; ?]
 *   ORDER BY ocurrido_en DESC, id DESC LIMIT ?
 * </pre>
 * El desempate por {@code id} hace determinista el orden dentro de una misma página.
 */
@Component
class MovimientoQueryAdapter implements MovimientoQueryPort {

    private static final Sort ORDEN = Sort.by(Sort.Order.desc("ocurridoEn"), Sort.Order.desc("id"));

    private final MovimientoJpaRepository repositorio;
    private final CreditoPersistenceMapper mapper;

    MovimientoQueryAdapter(MovimientoJpaRepository repositorio, CreditoPersistenceMapper mapper) {
        this.repositorio = repositorio;
        this.mapper = mapper;
    }

    @Override
    public List<Movimiento> buscar(CreditoId creditoId, Instant antesDe, int limite) {
        // Siempre la página 0 con "limite" elementos: el cursor reemplaza al desplazamiento (OFFSET).
        Pageable pagina = PageRequest.of(0, limite, ORDEN);
        List<MovimientoEntity> filas = antesDe == null
                ? repositorio.findByCreditoId(creditoId.valor(), pagina)
                : repositorio.findByCreditoIdAndOcurridoEnLessThan(creditoId.valor(), antesDe, pagina);
        return filas.stream().map(mapper::aDominio).toList();
    }
}
