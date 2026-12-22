package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Respuesta de «iniciar» y de «confirmar» un pago en línea: el intento, su estado y, mientras siga PENDIENTE, la URL
 * del formulario de la pasarela a la que se envía al cliente. {@code valor} sale con dos decimales exactos.
 * {@code urlPago} y {@code motivo} son nulos cuando no aplican; {@code motivo} es un campo nuevo que los clientes
 * anteriores pueden ignorar.
 */
public record PagoEnLineaResponse(
        UUID intentoId,
        UUID creditoId,
        int numeroCuota,
        BigDecimal valor,
        String estado,
        String urlPago,
        String motivo) {

    public static PagoEnLineaResponse de(PagoEnLinea pago) {
        return new PagoEnLineaResponse(pago.intentoId().valor(), pago.creditoId().valor(), pago.numeroCuota(),
                pago.valor().valor(), pago.estado().name(), pago.urlPago(), pago.motivo());
    }
}
