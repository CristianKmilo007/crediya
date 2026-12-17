package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoCredito;
import java.time.Instant;

/**
 * Puerto de entrada: un cliente paga una cuota completa de uno de sus créditos.
 *
 * <p>Exige una llave de idempotencia (el encabezado {@code Idempotency-Key}): si el cliente repite la petición
 * con la misma llave (por ejemplo, por un doble clic o un reintento tras un corte de red), la segunda se rechaza
 * con 409 PAGO_DUPLICADO en lugar de intentar un segundo pago.
 */
public interface PagarCuotaUseCase {

    PagoRealizado pagar(CreditoId id, ClienteId clienteId, int numeroCuota, String llaveIdempotencia);

    /** Resultado de un pago exitoso. */
    record PagoRealizado(CreditoId creditoId, int numeroCuota, Dinero valor, Dinero saldoPendiente,
                         EstadoCredito estadoCredito, Instant pagadoEn) {
    }
}
