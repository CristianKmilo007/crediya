package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Respuesta de «iniciar un pago en línea»: el intento y la URL del formulario de la pasarela, a la que se envía al
 * cliente. {@code valor} sale con dos decimales exactos.
 */
public record PagoEnLineaResponse(
        UUID intentoId,
        UUID creditoId,
        int numeroCuota,
        BigDecimal valor,
        String estado,
        String urlPago) {

    public static PagoEnLineaResponse de(PagoEnLinea pago) {
        return new PagoEnLineaResponse(pago.intentoId().valor(), pago.creditoId().valor(), pago.numeroCuota(),
                pago.valor().valor(), pago.estado().name(), pago.urlPago());
    }
}
