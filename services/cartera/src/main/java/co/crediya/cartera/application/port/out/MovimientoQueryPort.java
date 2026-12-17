package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Movimiento;
import java.time.Instant;
import java.util.List;

/**
 * Puerto de salida de solo lectura: historial de movimientos paginado por cursor ("keyset").
 *
 * <p>Por qué keyset y no {@code OFFSET}: con {@code OFFSET n} la base de datos debe recorrer y descartar las n filas
 * anteriores, así que cada página cuesta más que la anterior; además, si entra un movimiento nuevo mientras el
 * usuario pagina, las filas se corren y se repiten o se saltan elementos. Con keyset ("dame lo anterior a este
 * instante") el índice {@code (credito_id, ocurrido_en DESC, id DESC)} lleva directo al punto de partida: costo
 * constante y páginas estables.
 *
 * <p><b>Limitación:</b> el cursor es solo {@code ocurrido_en}; si dos movimientos tuvieran exactamente el mismo
 * instante y quedaran en páginas distintas, el segundo se saltaría. En la práctica los movimientos de un crédito
 * ocurren con microsegundos de diferencia; un cursor compuesto {@code (ocurrido_en, id)} lo resolvería del todo.
 */
public interface MovimientoQueryPort {

    /**
     * Devuelve hasta {@code limite} movimientos, del más reciente al más antiguo, ocurridos antes de {@code antesDe}
     * (o desde el más reciente si {@code antesDe} es nulo).
     */
    List<Movimiento> buscar(CreditoId creditoId, Instant antesDe, int limite);
}
