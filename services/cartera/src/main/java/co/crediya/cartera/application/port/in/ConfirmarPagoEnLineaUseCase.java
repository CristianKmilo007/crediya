package co.crediya.cartera.application.port.in;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.IntentoPagoId;

/**
 * Puerto de entrada: el cliente vuelve de la pasarela y pide confirmar su pago.
 *
 * <p>La confirmación nunca se basa en lo que informe el navegador: cartera consulta el cobro a la pasarela, servidor a
 * servidor, y solo si la pasarela lo dio por completado aplica el pago a la cuota. Es seguro repetirla (recargar la
 * página, o coincidir con el reconciliador programado): el pago se aplica una sola vez.
 */
public interface ConfirmarPagoEnLineaUseCase {

    /**
     * Confirma el intento y devuelve el estado en que quedó. Un intento ya terminado (APROBADO, RECHAZADO o FALLIDO), o
     * uno pendiente que todavía no tiene cobro, se devuelve tal cual sin consultar a la pasarela.
     *
     * @param intentoId identificador del intento, tal como lo recibió el cliente en la URL de retorno
     * @param clienteId cliente autenticado; el intento de otro cliente responde como inexistente
     * @throws co.crediya.cartera.domain.RecursoNoEncontradoException si el intento no existe o es de otro cliente
     * @throws co.crediya.cartera.application.port.out.PasarelaNoDisponibleException si no se pudo consultar el cobro; el
     *         intento queda como estaba
     */
    PagoEnLinea confirmar(IntentoPagoId intentoId, ClienteId clienteId);

    /**
     * Resultado de confirmar un intento con la pasarela. Lo comparten la confirmación del cliente, el inicio de un pago y
     * el reconciliador.
     *
     * @param pago   el intento, en el estado en que quedó
     * @param cambio {@code true} si esta llamada cambió el intento (lo aprobó, rechazó o venció)
     */
    record Confirmado(PagoEnLinea pago, boolean cambio) {
    }
}
