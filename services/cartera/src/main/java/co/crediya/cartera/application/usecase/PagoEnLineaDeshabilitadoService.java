package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;

/**
 * Pago en línea cuando el modo de pago activo es el simulado ({@code PAGOS_PASARELA=simulada}): rechaza toda
 * petición con 409 PAGO_EN_LINEA_DESHABILITADO. Así el endpoint existe siempre y el cliente recibe una explicación,
 * en lugar de un 404 que no dice qué pasó.
 */
public class PagoEnLineaDeshabilitadoService implements IniciarPagoEnLineaUseCase {

    @Override
    public PagoEnLinea iniciar(CreditoId creditoId, ClienteId clienteId, String nombreCliente, int numeroCuota) {
        throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_LINEA_DESHABILITADO,
                "El pago en línea no está habilitado. Pague la cuota con el pago simulado.");
    }
}
