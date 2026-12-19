package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Movimiento;
import java.time.Instant;
import java.util.List;

/**
 * Puerto de entrada: historial de movimientos de un crédito, del más reciente al más antiguo, paginado por cursor
 * ("keyset"). El cliente pide la primera página sin cursor y las siguientes con el {@code siguienteCursor} recibido.
 */
public interface ListarMovimientosUseCase {

    /**
     * @param antesDe cursor: solo movimientos ocurridos estrictamente antes de este instante; nulo = primera página
     * @param limite  tamaño de página (la capa web lo limita entre 1 y 100)
     */
    PaginaMovimientos listar(CreditoId id, ClienteId clienteId, Instant antesDe, int limite);

    /**
     * Una página de resultados.
     *
     * @param siguienteCursor {@code ocurridoEn} del último elemento si hay más páginas; nulo si ya no hay más
     */
    record PaginaMovimientos(List<Movimiento> items, Instant siguienteCursor) {
    }
}
