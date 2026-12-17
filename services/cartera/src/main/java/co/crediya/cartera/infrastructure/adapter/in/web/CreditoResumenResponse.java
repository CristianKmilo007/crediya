package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.EstadoCredito;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Elemento de la lista {@code GET /api/creditos}: un resumen del crédito, sin el calendario completo.
 * {@code proximaCuota} es nulo cuando el crédito ya está pagado. Los montos son números con 2 decimales.
 */
public record CreditoResumenResponse(
        UUID id,
        UUID solicitudId,
        BigDecimal monto,
        BigDecimal saldoPendiente,
        BigDecimal cuotaMensual,
        int plazoMeses,
        int cuotasPagadas,
        EstadoCredito estado,
        Instant desembolsadoEn,
        ProximaCuota proximaCuota) {

    /** La cuota que el cliente debe pagar a continuación. */
    public record ProximaCuota(int numero, LocalDate fechaVencimiento, BigDecimal valor) {
    }

    public static CreditoResumenResponse de(Credito c) {
        ProximaCuota proxima = c.proximaCuota()
                .map(q -> new ProximaCuota(q.numero(), q.fechaVencimiento(), q.valor().valor()))
                .orElse(null);
        return new CreditoResumenResponse(c.id().valor(), c.solicitudId().valor(), c.monto().valor(),
                c.saldoPendiente().valor(), c.cuotaMensual().valor(), c.plazoMeses(), c.cuotasPagadas(),
                c.estado(), c.desembolsadoEn(), proxima);
    }
}
