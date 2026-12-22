package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.IntentoPagoId;

/**
 * Confirmación de pagos en línea cuando el modo de pago activo es el simulado ({@code PAGOS_PASARELA=simulada}):
 * rechaza toda petición con 409 PAGO_EN_LINEA_DESHABILITADO, igual que {@link PagoEnLineaDeshabilitadoService}.
 */
public class ConfirmarPagoEnLineaDeshabilitadoService implements ConfirmarPagoEnLineaUseCase {

    @Override
    public PagoEnLinea confirmar(IntentoPagoId intentoId, ClienteId clienteId) {
        throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_LINEA_DESHABILITADO,
                "El pago en línea no está habilitado. Pague la cuota con el pago simulado.");
    }
}
