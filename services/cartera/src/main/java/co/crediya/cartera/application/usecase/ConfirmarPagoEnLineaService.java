package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;

/**
 * Caso de uso: confirmar el pago en línea de un cliente cuando vuelve de la pasarela.
 *
 * <p>Comprueba que el intento sea del cliente (uno ajeno responde igual que uno inexistente, para no revelar que existe)
 * y delega en {@link ConfirmadorDeCobros}, que consulta a la pasarela y aplica el resultado. No es transaccional: la
 * llamada a la pasarela queda fuera de toda transacción y la parte transaccional vive en
 * {@link AplicarResultadoCobroService}.
 */
public class ConfirmarPagoEnLineaService implements ConfirmarPagoEnLineaUseCase {

    private final IntentoPagoRepositoryPort intentos;
    private final ConfirmadorDeCobros confirmador;

    public ConfirmarPagoEnLineaService(IntentoPagoRepositoryPort intentos, ConfirmadorDeCobros confirmador) {
        this.intentos = intentos;
        this.confirmador = confirmador;
    }

    @Override
    public PagoEnLinea confirmar(IntentoPagoId intentoId, ClienteId clienteId) {
        return intentos.buscarPorId(intentoId)
                .filter(intento -> intento.clienteId().equals(clienteId))
                .map(confirmador::confirmar)
                .orElseThrow(() -> RecursoNoEncontradoException.intentoPago(intentoId))
                .pago();
    }
}
