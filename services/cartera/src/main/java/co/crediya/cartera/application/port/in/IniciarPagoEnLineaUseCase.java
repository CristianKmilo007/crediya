package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;

/**
 * Puerto de entrada: un cliente empieza a pagar una cuota de uno de sus créditos en la pasarela en línea.
 *
 * <p>No aplica el pago: crea (o reutiliza) un intento de pago y un cobro en la pasarela, y devuelve la URL del
 * formulario donde el cliente paga con su tarjeta. La cuota solo se marca pagada cuando la pasarela confirma el cobro.
 *
 * <p>Es seguro repetirlo: mientras la cuota tenga un intento pendiente con cobro, se devuelve ese mismo intento sin
 * crear otro cobro en la pasarela.
 */
public interface IniciarPagoEnLineaUseCase {

    /**
     * @param creditoId     crédito a pagar
     * @param clienteId     cliente autenticado; un crédito de otro cliente responde como inexistente
     * @param nombreCliente nombre completo del cliente, para el formulario de la pasarela (puede ser nulo)
     * @param numeroCuota   número de la cuota, que debe ser la siguiente pendiente
     */
    PagoEnLinea iniciar(CreditoId creditoId, ClienteId clienteId, String nombreCliente, int numeroCuota);

    /**
     * El intento de pago, en el estado en que quedó.
     *
     * @param intentoId   identificador del intento (también es la referencia del cobro en la pasarela)
     * @param creditoId   crédito al que pertenece la cuota
     * @param numeroCuota número de la cuota
     * @param valor       valor que se cobra: el de la cuota completa
     * @param estado      estado del intento
     * @param urlPago     URL del formulario de pago de la pasarela, a la que se envía al cliente; solo viene mientras el
     *                    intento sigue PENDIENTE (en cualquier otro estado ya no hay nada que pagar en ese formulario)
     * @param motivo      explicación cuando el intento terminó mal (rechazado o vencido) o cuando el cobro se aprobó
     *                    pero requiere atención manual; es nulo en los demás casos
     */
    record PagoEnLinea(IntentoPagoId intentoId, CreditoId creditoId, int numeroCuota, Dinero valor,
                       EstadoIntentoPago estado, String urlPago, String motivo) {

        /** La vista de un intento: la URL de pago solo se entrega mientras el intento esté PENDIENTE. */
        public static PagoEnLinea de(IntentoPago intento) {
            String url = intento.estaPendiente() ? intento.urlPago() : null;
            return new PagoEnLinea(intento.id(), intento.creditoId(), intento.numeroCuota(), intento.valor(),
                    intento.estado(), url, intento.motivo());
        }
    }
}
