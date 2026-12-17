package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.ListarMovimientosUseCase.PaginaMovimientos;
import co.crediya.cartera.domain.TipoMovimiento;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Respuesta de {@code GET /api/creditos/{id}/movimientos}: una página del historial.
 * {@code siguienteCursor} es el valor que se envía como {@code antesDe} para pedir la página siguiente, o nulo si
 * ya no hay más. {@code numeroCuota} es nulo en el desembolso.
 */
public record MovimientosResponse(List<MovimientoResponse> items, Instant siguienteCursor) {

    public record MovimientoResponse(UUID id, TipoMovimiento tipo, BigDecimal valor, BigDecimal saldoDespues,
                                     Integer numeroCuota, Instant ocurridoEn) {
    }

    public static MovimientosResponse de(PaginaMovimientos pagina) {
        List<MovimientoResponse> items = pagina.items().stream()
                .map(m -> new MovimientoResponse(m.id(), m.tipo(), m.valor().valor(), m.saldoDespues().valor(),
                        m.numeroCuota(), m.ocurridoEn()))
                .toList();
        return new MovimientosResponse(items, pagina.siguienteCursor());
    }
}
