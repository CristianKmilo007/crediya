package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.EstadoCuota;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Respuesta de {@code GET /api/creditos/{id}}: el crédito con su calendario completo de cuotas.
 * {@code tasaEfectivaAnual} es un porcentaje (24.50 = 24,50 % E.A.); los montos tienen 2 decimales;
 * {@code fechaVencimiento} es una fecha ISO ({@code 2027-01-17}) y los instantes son ISO-8601 en UTC.
 */
public record CreditoDetalleResponse(
        UUID id,
        UUID solicitudId,
        BigDecimal monto,
        BigDecimal saldoPendiente,
        BigDecimal tasaEfectivaAnual,
        int plazoMeses,
        BigDecimal cuotaMensual,
        EstadoCredito estado,
        Instant desembolsadoEn,
        List<CuotaResponse> cuotas) {

    /** Una cuota del calendario; {@code pagadaEn} es nulo mientras esté pendiente. */
    public record CuotaResponse(int numero, LocalDate fechaVencimiento, BigDecimal valor, BigDecimal capital,
                                BigDecimal interes, EstadoCuota estado, Instant pagadaEn) {
    }

    public static CreditoDetalleResponse de(Credito c) {
        List<CuotaResponse> cuotas = c.cuotas().stream()
                .map(q -> new CuotaResponse(q.numero(), q.fechaVencimiento(), q.valor().valor(), q.capital().valor(),
                        q.interes().valor(), q.estado(), q.pagadaEn()))
                .toList();
        return new CreditoDetalleResponse(c.id().valor(), c.solicitudId().valor(), c.monto().valor(),
                c.saldoPendiente().valor(), c.tasa().efectivaAnualPorcentaje(), c.plazoMeses(),
                c.cuotaMensual().valor(), c.estado(), c.desembolsadoEn(), cuotas);
    }
}
