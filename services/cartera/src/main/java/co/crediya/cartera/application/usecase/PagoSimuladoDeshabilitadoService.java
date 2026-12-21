package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;

/**
 * Pago simulado cuando el modo de pago activo es una pasarela en línea ({@code PAGOS_PASARELA=openpay}): rechaza toda
 * petición con 409 PAGO_SIMULADO_DESHABILITADO. Sin esta barrera, un cliente podría marcar una cuota como pagada
 * llamando a la API directamente, sin pasar por la pasarela.
 */
public class PagoSimuladoDeshabilitadoService implements PagarCuotaUseCase {

    @Override
    public PagoRealizado pagar(CreditoId id, ClienteId clienteId, int numeroCuota, String llaveIdempotencia) {
        throw new ConflictoDeEstadoException(CodigoError.PAGO_SIMULADO_DESHABILITADO,
                "El pago simulado no está habilitado. Pague la cuota en línea desde el detalle del crédito.");
    }
}
