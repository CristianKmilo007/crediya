package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.PagarCuotaUseCase.PagoRealizado;
import co.crediya.cartera.domain.EstadoCredito;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Respuesta de un pago exitoso: lo pagado y cómo queda el crédito. */
public record PagoResponse(
        UUID creditoId,
        int numeroCuota,
        BigDecimal valor,
        BigDecimal saldoPendiente,
        EstadoCredito estadoCredito,
        Instant pagadoEn) {

    public static PagoResponse de(PagoRealizado p) {
        return new PagoResponse(p.creditoId().valor(), p.numeroCuota(), p.valor().valor(),
                p.saldoPendiente().valor(), p.estadoCredito(), p.pagadoEn());
    }
}
