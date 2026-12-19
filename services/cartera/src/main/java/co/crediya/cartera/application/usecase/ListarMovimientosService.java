package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.MovimientoQueryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Movimiento;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Instant;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: una página del historial de movimientos de un crédito propio.
 *
 * <p>Truco habitual de la paginación por cursor: se piden {@code limite + 1} filas. Si llega la fila extra, hay
 * más páginas y el cursor es el instante del último elemento que SÍ se devuelve; si no llega, era la última página.
 * Así se sabe si hay más sin hacer una consulta de conteo.
 */
public class ListarMovimientosService implements ListarMovimientosUseCase {

    private final CreditoRepositoryPort creditos;
    private final MovimientoQueryPort movimientos;

    public ListarMovimientosService(CreditoRepositoryPort creditos, MovimientoQueryPort movimientos) {
        this.creditos = creditos;
        this.movimientos = movimientos;
    }

    @Override
    @Transactional(readOnly = true)
    public PaginaMovimientos listar(CreditoId id, ClienteId clienteId, Instant antesDe, int limite) {
        if (limite < 1) {
            throw new IllegalArgumentException("El límite debe ser al menos 1: " + limite);
        }
        if (!creditos.existeDeCliente(id, clienteId)) {
            throw RecursoNoEncontradoException.credito(id);
        }
        List<Movimiento> filas = movimientos.buscar(id, antesDe, limite + 1);
        boolean hayMas = filas.size() > limite;
        List<Movimiento> pagina = hayMas ? filas.subList(0, limite) : filas;
        Instant siguienteCursor = hayMas ? pagina.get(pagina.size() - 1).ocurridoEn() : null;
        return new PaginaMovimientos(List.copyOf(pagina), siguienteCursor);
    }
}
