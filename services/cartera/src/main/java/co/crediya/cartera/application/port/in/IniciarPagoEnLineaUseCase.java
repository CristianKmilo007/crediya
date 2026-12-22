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
 * <p>No aplica el pago: crea (o reutiliza) un intento de pago y su página de pago en la pasarela, y devuelve la URL de
 * esa página, donde el cliente elige cómo pagar (tarjeta, PSE o efectivo). La cuota solo se marca pagada cuando la
 * pasarela confirma el pago.
 *
 * <p>Es seguro repetirlo: mientras la cuota tenga un intento pendiente con página de pago, se devuelve ese mismo intento
 * sin crear otra página. Si el cliente ya tiene un pago en marcha (por ejemplo, efectivo por pagar en un punto de pago),
 * la respuesta es PENDIENTE sin URL y con un motivo que lo explica, para que no pague dos veces.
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
     * @param urlPago     URL de la página de pago de la pasarela, a la que se envía al cliente; solo viene mientras el
     *                    intento sigue PENDIENTE y no hay un pago en marcha (en cualquier otro caso no hay nada que pagar
     *                    en esa página)
     * @param motivo      explicación cuando el intento terminó mal (rechazado o vencido), cuando el pago se aprobó pero
     *                    requiere atención manual, cuando hay un pago en marcha o cuando el último intento de pago
     *                    falló pero la página sigue abierta; es nulo en los demás casos
     */
    record PagoEnLinea(IntentoPagoId intentoId, CreditoId creditoId, int numeroCuota, Dinero valor,
                       EstadoIntentoPago estado, String urlPago, String motivo) {

        /** La vista de un intento: la URL de pago solo se entrega mientras el intento esté PENDIENTE. */
        public static PagoEnLinea de(IntentoPago intento) {
            String url = intento.estaPendiente() ? intento.urlPago() : null;
            return new PagoEnLinea(intento.id(), intento.creditoId(), intento.numeroCuota(), intento.valor(),
                    intento.estado(), url, intento.motivo());
        }

        /** El mismo intento con otro motivo (por ejemplo, el del último intento de pago fallido). */
        public PagoEnLinea conMotivo(String nuevoMotivo) {
            return new PagoEnLinea(intentoId, creditoId, numeroCuota, valor, estado, urlPago, nuevoMotivo);
        }

        /**
         * La vista de un intento que sigue PENDIENTE pero con un pago en marcha: no lleva URL, para que el cliente no
         * pague otra vez mientras el primer pago termina, y lleva el motivo que explica qué está pasando.
         */
        public static PagoEnLinea enMarcha(IntentoPago intento, String motivo) {
            return new PagoEnLinea(intento.id(), intento.creditoId(), intento.numeroCuota(), intento.valor(),
                    intento.estado(), null, motivo);
        }
    }
}
