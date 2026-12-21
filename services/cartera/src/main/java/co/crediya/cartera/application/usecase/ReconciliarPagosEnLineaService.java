package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.domain.IntentoPago;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Caso de uso: reconciliar los pagos en línea pendientes a los que el cliente no volvió.
 *
 * <p>En cada pasada busca los intentos PENDIENTES con cobro creados entre {@code ahora - ventana} y
 * {@code ahora - edadMinima} (a lo sumo {@code lote}) y los confirma por el mismo camino que la página de retorno, como
 * una tarea del sistema: no hay cliente autenticado ni comprobación de dueño. Un intento más viejo que la vigencia que la
 * pasarela todavía reporta pendiente se da por vencido (lo decide {@link AplicarResultadoCobroService}).
 *
 * <p>El fallo de un intento (pasarela caída o cualquier otro error) no detiene la pasada: se anota un aviso, sin datos
 * sensibles, y se sigue con el siguiente. No es transaccional: cada confirmación abre su propia transacción corta.
 */
public class ReconciliarPagosEnLineaService implements ReconciliarPagosEnLineaUseCase {

    private static final System.Logger LOG = System.getLogger(ReconciliarPagosEnLineaService.class.getName());

    private final IntentoPagoRepositoryPort intentos;
    private final ConfirmadorDeCobros confirmador;
    private final Clock reloj;
    private final Duration edadMinima;
    private final Duration ventana;
    private final int lote;

    /**
     * @param edadMinima edad mínima de un intento para revisarlo: da tiempo a que el cliente vuelva por su cuenta
     * @param ventana    edad máxima de un intento para revisarlo; debe ser mayor que la vigencia, para que los vencidos
     *                   todavía entren y se puedan cerrar
     * @param lote       máximo de intentos por pasada
     */
    public ReconciliarPagosEnLineaService(IntentoPagoRepositoryPort intentos, ConfirmadorDeCobros confirmador,
                                          Clock reloj, Duration edadMinima, Duration ventana, int lote) {
        this.intentos = intentos;
        this.confirmador = confirmador;
        this.reloj = reloj;
        this.edadMinima = edadMinima;
        this.ventana = ventana;
        this.lote = lote;
    }

    @Override
    public Resumen reconciliar() {
        Instant ahora = reloj.instant();
        List<IntentoPago> candidatos = intentos.buscarPendientesConCobro(ahora.minus(ventana), ahora.minus(edadMinima),
                lote);
        int cambiados = 0;
        int fallidos = 0;
        for (IntentoPago candidato : candidatos) {
            try {
                Confirmado confirmado = confirmador.confirmar(candidato);
                if (confirmado.cambio()) {
                    cambiados++;
                }
            } catch (RuntimeException e) {
                fallidos++;
                // Solo el identificador y el tipo del error: ningún dato del cliente ni de la pasarela.
                LOG.log(System.Logger.Level.WARNING,
                        "No se pudo reconciliar el intento de pago {0}: {1}. Se reintenta en la próxima pasada.",
                        candidato.id(), e.getClass().getSimpleName());
            }
        }
        return new Resumen(candidatos.size(), cambiados, fallidos);
    }
}
