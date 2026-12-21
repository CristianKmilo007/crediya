package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;

/**
 * La parte transaccional de la confirmación de un pago en línea: aplica a un intento lo que la pasarela dijo del cobro.
 *
 * <p>Es una clase aparte de {@link ConfirmadorDeCobros} a propósito. La consulta a la pasarela es una llamada HTTP y no
 * debe ocurrir dentro de una transacción de base de datos, así que {@code ConfirmadorDeCobros} (sin transacción)
 * consulta primero y llama aquí después. Además, en Spring llamar a un método {@code @Transactional} de la misma clase
 * no abre transacción, por lo que la parte transaccional tenía que vivir en otro bean.
 *
 * <p>Todo ocurre en una sola transacción: se bloquea la fila del intento ({@code PESSIMISTIC_WRITE}), se comprueba de
 * nuevo que siga PENDIENTE con el mismo cobro (otra confirmación pudo ganar mientras se consultaba a la pasarela) y
 * recién entonces se aplica el resultado. El bloqueo y esa segunda comprobación garantizan que confirmar dos veces, o
 * confirmar mientras corre el reconciliador, aplique el pago una sola vez.
 */
public class AplicarResultadoCobroService {

    private static final System.Logger LOG = System.getLogger(AplicarResultadoCobroService.class.getName());

    /** Motivo con el que se cierra un intento que la pasarela sigue reportando pendiente después de su vigencia. */
    static final String MOTIVO_VENCIDO = "El intento de pago venció sin completarse. Inicie un nuevo pago.";
    /** Motivo cuando la pasarela rechazó el cobro y no informó la razón. */
    static final String MOTIVO_RECHAZADO = "La pasarela rechazó el cobro.";
    /** Nota cuando la pasarela cobró una cuota que ya estaba pagada: el dinero hay que devolverlo a mano. */
    static final String MOTIVO_CUOTA_YA_PAGADA = "La cuota ya estaba pagada cuando Openpay aprobó el cobro; "
            + "el cobro requiere un reembolso manual.";

    private final IntentoPagoRepositoryPort intentos;
    private final CreditoRepositoryPort creditos;
    private final AplicarPagoService aplicador;
    private final Clock reloj;

    public AplicarResultadoCobroService(IntentoPagoRepositoryPort intentos, CreditoRepositoryPort creditos,
                                        AplicarPagoService aplicador, Clock reloj) {
        this.intentos = intentos;
        this.creditos = creditos;
        this.aplicador = aplicador;
        this.reloj = reloj;
    }

    /**
     * Aplica el resultado del cobro al intento, en una transacción.
     *
     * <ul>
     *   <li>Si el intento ya no está PENDIENTE o su cobro cambió, no toca nada y devuelve su estado actual.</li>
     *   <li>Cobro completado: aplica el pago a la cuota (con {@link AplicarPagoService}, en esta misma transacción) y
     *       marca el intento APROBADO. Si la cuota ya estaba pagada, NO la vuelve a aplicar ni falla: marca el intento
     *       APROBADO con una nota que indica que el cobro requiere un reembolso manual.</li>
     *   <li>Cobro rechazado: marca el intento RECHAZADO con la razón de la pasarela.</li>
     *   <li>Cobro pendiente: lo deja PENDIENTE, salvo que haya superado la vigencia; entonces lo marca RECHAZADO.</li>
     * </ul>
     *
     * @param intentoId     intento a actualizar
     * @param transaccionId cobro que se consultó; si el intento ya tiene otro, el resultado no le corresponde
     * @param resultado     lo que la pasarela respondió
     * @param vigencia      cuánto puede esperar un intento pendiente antes de darlo por vencido
     */
    @Transactional
    public Confirmado aplicar(IntentoPagoId intentoId, String transaccionId, ResultadoCobro resultado,
                              Duration vigencia) {
        IntentoPago intento = intentos.buscarPorIdParaActualizar(intentoId)
                .orElseThrow(() -> RecursoNoEncontradoException.intentoPago(intentoId));
        if (!intento.estaPendiente() || !transaccionId.equals(intento.transaccionId())) {
            return new Confirmado(PagoEnLinea.de(intento), false);
        }

        Instant ahora = reloj.instant();
        switch (resultado.estado()) {
            case APROBADO -> aprobar(intento, ahora);
            case RECHAZADO -> intento.rechazar(motivoDeRechazo(resultado), ahora);
            case PENDIENTE -> {
                if (!intento.creadoEn().plus(vigencia).isBefore(ahora)) {
                    return new Confirmado(PagoEnLinea.de(intento), false);
                }
                intento.rechazar(MOTIVO_VENCIDO, ahora);
            }
        }
        intentos.guardar(intento);
        return new Confirmado(PagoEnLinea.de(intento), true);
    }

    /** Aplica el pago a la cuota y aprueba el intento; si la cuota ya estaba pagada, solo aprueba con la nota. */
    private void aprobar(IntentoPago intento, Instant ahora) {
        Credito credito = creditos.buscarPorId(intento.creditoId())
                .orElseThrow(() -> RecursoNoEncontradoException.credito(intento.creditoId()));
        if (cuotaYaPagada(credito, intento.numeroCuota())) {
            // Solo identificadores: sin datos del cliente ni de la pasarela.
            LOG.log(System.Logger.Level.WARNING,
                    "La pasarela aprobó el intento {0} del crédito {1}, cuota {2}, pero la cuota ya estaba pagada: "
                            + "el cobro requiere un reembolso manual.",
                    intento.id(), intento.creditoId(), intento.numeroCuota());
            intento.aprobar(MOTIVO_CUOTA_YA_PAGADA, ahora);
            return;
        }
        aplicador.aplicar(intento.creditoId(), intento.clienteId(), intento.numeroCuota());
        intento.aprobar(ahora);
    }

    /** Un crédito ya pagado por completo cuenta como cuota ya pagada, aunque llegue por otro camino. */
    private static boolean cuotaYaPagada(Credito credito, int numeroCuota) {
        return credito.estado() == EstadoCredito.PAGADO
                || credito.cuotas().stream().anyMatch(c -> c.numero() == numeroCuota && c.estaPagada());
    }

    private static String motivoDeRechazo(ResultadoCobro resultado) {
        String motivo = resultado.motivo();
        return motivo == null || motivo.isBlank() ? MOTIVO_RECHAZADO : motivo;
    }
}
