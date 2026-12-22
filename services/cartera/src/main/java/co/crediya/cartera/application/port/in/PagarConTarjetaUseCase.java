package co.crediya.cartera.application.port.in;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;

/**
 * Puerto de entrada: un cliente paga la siguiente cuota de uno de sus créditos con una tarjeta que guardó en la
 * pasarela, sin pasar por la página de pago.
 *
 * <p>Usa el mismo modelo de intentos que el pago por la página: crea un intento (con método de pago
 * {@code TARJETA_GUARDADA}), cobra a la tarjeta y responde con el intento. La cuota solo se marca pagada cuando la
 * pasarela confirma el cobro, y de ahí en adelante el intento lo resuelven la confirmación y el reconciliador de siempre.
 *
 * <p>La respuesta es la misma {@link PagoEnLinea} del pago por la página:
 * <ul>
 *   <li>APROBADO: se cobró y el pago ya se aplicó a la cuota;</li>
 *   <li>PENDIENTE con URL: el banco pide 3D Secure; se envía al cliente a esa página;</li>
 *   <li>PENDIENTE sin URL: el cobro está en marcha o no se supo su resultado; el motivo lo explica y el cliente vuelve a
 *       consultar;</li>
 *   <li>RECHAZADO: el banco o la pasarela rechazó el cobro (con un motivo corto) o la tarjeta ya no existe.</li>
 * </ul>
 */
public interface PagarConTarjetaUseCase {

    /**
     * @param creditoId       crédito a pagar
     * @param clienteId       cliente autenticado; un crédito de otro cliente responde como inexistente
     * @param numeroCuota     número de la cuota, que debe ser la siguiente pendiente
     * @param tarjetaId       tarjeta guardada con la que se paga; debe ser del cliente (si no, 404 TARJETA_NO_ENCONTRADA)
     * @param deviceSessionId sesión del dispositivo para el antifraude de la pasarela
     */
    PagoEnLinea pagar(CreditoId creditoId, ClienteId clienteId, int numeroCuota, String tarjetaId,
                      String deviceSessionId);
}
