package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.MetodoPagoIntento;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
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
    /** Motivo con el que se cierra un intento de página cuando el cliente decide pagar con una tarjeta guardada. */
    static final String MOTIVO_PAGINA_CERRADA =
            "La página de pago se cerró porque eligió pagar con una tarjeta guardada.";
    /** Motivo cuando la pasarela rechazó el cobro y no informó la razón. */
    static final String MOTIVO_RECHAZADO = "La pasarela rechazó el cobro.";
    /** Nota cuando la pasarela cobró una cuota que ya estaba pagada: el dinero hay que devolverlo a mano. */
    static final String MOTIVO_CUOTA_YA_PAGADA = "La cuota ya estaba pagada cuando Openpay aprobó el cobro; "
            + "el cobro requiere un reembolso manual.";

    /** Motivo con el que se cierra un pago que Openpay sigue reportando en marcha después de su vigencia. */
    static final String MOTIVO_EN_PROCESO_VENCIDO =
            "Openpay no confirmó el pago dentro del plazo. Si no alcanzó a pagar, inicie un nuevo pago.";
    /** Motivo mientras hay un pago en marcha del que no se conoce un plazo (por ejemplo, un pago por PSE). */
    static final String MOTIVO_EN_PROCESO =
            "Tiene un pago en curso. Espere unos minutos a que se confirme y vuelva a consultar.";
    /**
     * Motivo mientras un cobro con tarjeta guardada todavía no aparece en la pasarela. Es el mismo texto con que
     * {@code PagarConTarjetaService} responde cuando no supo si el cobro se hizo.
     */
    static final String MOTIVO_CONFIRMANDO_TARJETA =
            "Estamos confirmando el pago con Openpay. Espere unos minutos y vuelva a consultar.";
    /** Motivo mientras un cobro con tarjeta guardada está en marcha y no hay página de 3D Secure: el banco confirma. */
    static final String MOTIVO_EN_MARCHA_TARJETA =
            "Openpay está confirmando el pago con su banco. Espere unos minutos y vuelva a consultar.";
    /** Zona horaria en que se le muestra al cliente el plazo para pagar en efectivo. */
    static final ZoneId ZONA_CLIENTE = ZoneId.of("America/Bogota");
    /** Formato del plazo: «22 de diciembre a las 3:04 p. m.», en español de Colombia. */
    private static final DateTimeFormatter FORMATO_PLAZO =
            DateTimeFormatter.ofPattern("d 'de' MMMM 'a las' h:mm a", Locale.forLanguageTag("es-CO"))
                    .withZone(ZONA_CLIENTE);

    private final IntentoPagoRepositoryPort intentos;
    private final CreditoRepositoryPort creditos;
    private final AplicarPagoService aplicador;
    private final Clock reloj;
    private final Duration vigenciaPagoEnCurso;

    /**
     * @param vigenciaPagoEnCurso lo máximo que, desde que se creó el intento, se espera a que Openpay termine un pago
     *                            que informa en marcha (efectivo antes del plazo de la página, o PSE esperando al
     *                            banco); pasado ese tiempo el intento se cierra como RECHAZADO
     */
    public AplicarResultadoCobroService(IntentoPagoRepositoryPort intentos, CreditoRepositoryPort creditos,
                                        AplicarPagoService aplicador, Clock reloj, Duration vigenciaPagoEnCurso) {
        this.intentos = intentos;
        this.creditos = creditos;
        this.aplicador = aplicador;
        this.reloj = reloj;
        this.vigenciaPagoEnCurso = vigenciaPagoEnCurso;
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
     *   <li>Sin pago todavía (el cliente no pagó, o sus intentos fallaron): lo deja PENDIENTE, con el motivo del último
     *       intento fallido si lo hubo, salvo que haya superado la vigencia; entonces lo marca RECHAZADO.
     *       <b>En un intento con tarjeta guardada</b> no hay página donde reintentar, así que es distinto: si la
     *       pasarela informa un fallo, el intento queda RECHAZADO enseguida con ese motivo; si no informa nada (el cobro
     *       aún no es visible), dentro de la vigencia responde un pago en marcha ({@link #MOTIVO_CONFIRMANDO_TARJETA}) y
     *       pasada la vigencia lo marca RECHAZADO ({@link #MOTIVO_VENCIDO}).</li>
     *   <li>Pago en marcha (el banco confirma, o el efectivo espera en un punto de pago): lo deja PENDIENTE sin tocar la
     *       base de datos y responde sin URL de pago, con un motivo que lo explica. La pasarela lo termina (completado,
     *       fallido o cancelado); si pasa la vigencia del pago en curso sin que lo haga, el intento se cierra como
     *       RECHAZADO para que un pago abandonado no bloquee la cuota para siempre.</li>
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
                if (intento.metodoPago() == MetodoPagoIntento.TARJETA_GUARDADA) {
                    Confirmado enMarcha = pendienteDeTarjeta(intento, resultado, vigencia, ahora);
                    if (enMarcha != null) {
                        return enMarcha;
                    }
                } else if (!intento.creadoEn().plus(vigencia).isBefore(ahora)) {
                    PagoEnLinea vigente = PagoEnLinea.de(intento);
                    // Si el cliente ya probó y falló, la página sigue abierta: se le dice por qué falló la última vez.
                    return new Confirmado(resultado.motivo() == null ? vigente : vigente.conMotivo(resultado.motivo()),
                            false);
                } else {
                    intento.rechazar(MOTIVO_VENCIDO, ahora);
                }
            }
            case EN_PROCESO -> {
                if (!intento.creadoEn().plus(vigenciaPagoEnCurso).isBefore(ahora)) {
                    // Aún dentro de la vigencia: no se cambia nada y no se entrega la URL, para impedir un segundo pago.
                    return new Confirmado(PagoEnLinea.enMarcha(intento, motivoEnProceso(resultado, ahora)), false);
                }
                // Openpay no terminó el pago a tiempo: se cierra para no bloquear la cuota por una referencia abandonada.
                intento.rechazar(MOTIVO_EN_PROCESO_VENCIDO, ahora);
            }
        }
        intentos.guardar(intento);
        return new Confirmado(PagoEnLinea.de(intento), true);
    }

    /**
     * Aplica, en una transacción, lo que la pasarela respondió al cobro con tarjeta guardada que {@code
     * PagarConTarjetaService} acaba de pedir. Ese servicio registra el intento con un cobro provisional ANTES de llamar
     * a la pasarela, así que mientras la llamada está en vuelo la confirmación o el reconciliador pueden haberlo
     * resuelto. Por eso aquí se bloquea la fila ({@code PESSIMISTIC_WRITE}, igual que en {@link #aplicar}) y solo se
     * cambia el intento si sigue PENDIENTE y con el mismo cobro provisional; si no, no se toca nada y se devuelve su
     * estado actual (el que dejó el otro camino).
     *
     * <ul>
     *   <li>COMPLETADO: pone el cobro real (o deja el provisional si la respuesta no trajo uno) y aprueba, aplicando el
     *       pago a la cuota en esta misma transacción, igual que {@link #aplicar} con un cobro aprobado: el pago se
     *       aplica una vez y {@code pago.aplicado} se publica una vez.</li>
     *   <li>EN_CURSO: pone el cobro real y la URL del 3D Secure si la hay; responde PENDIENTE con la URL o, sin ella, un
     *       pago en marcha.</li>
     *   <li>RECHAZADO: rechaza el intento con el motivo.</li>
     *   <li>INCIERTO: solo cambia el cobro si la respuesta trajo uno real; responde un pago en marcha.</li>
     * </ul>
     *
     * @param intentoId       intento al que corresponde la respuesta
     * @param cobroProvisional el cobro provisional con el que se registró el intento
     * @param resultado       lo que la pasarela respondió
     * @return el intento como lo deja esta operación, o como ya estaba si otro camino lo resolvió antes
     */
    @Transactional
    public PagoEnLinea aplicarCobroDeTarjeta(IntentoPagoId intentoId, String cobroProvisional,
                                             ResultadoCobroConTarjeta resultado) {
        IntentoPago intento = intentos.buscarPorIdParaActualizar(intentoId)
                .orElseThrow(() -> RecursoNoEncontradoException.intentoPago(intentoId));
        if (!intento.estaPendiente() || !cobroProvisional.equals(intento.transaccionId())) {
            return PagoEnLinea.de(intento);
        }
        Instant ahora = reloj.instant();
        String cobro = resultado.transaccionId() != null ? resultado.transaccionId() : cobroProvisional;
        switch (resultado.resultado()) {
            case COMPLETADO -> {
                intento.actualizarCobro(cobro, null, ahora);
                aprobar(intento, ahora);
                intentos.guardar(intento);
                return PagoEnLinea.de(intento);
            }
            case EN_CURSO -> {
                intento.actualizarCobro(cobro, resultado.urlPago(), ahora);
                intentos.guardar(intento);
                // Con URL, el banco pide 3D Secure: se envía al cliente allí. Sin URL, el banco todavía confirma.
                return intento.urlPago() != null ? PagoEnLinea.de(intento)
                        : PagoEnLinea.enMarcha(intento, MOTIVO_EN_MARCHA_TARJETA);
            }
            case RECHAZADO -> {
                intento.rechazar(resultado.motivo(), ahora);
                intentos.guardar(intento);
                return PagoEnLinea.de(intento);
            }
            default -> {
                // INCIERTO: Openpay pudo haber cobrado. El intento sigue PENDIENTE con su cobro, y la confirmación y el
                // reconciliador le preguntan a la pasarela por la referencia del intento.
                if (resultado.transaccionId() != null) {
                    intento.actualizarCobro(cobro, null, ahora);
                    intentos.guardar(intento);
                }
                return PagoEnLinea.enMarcha(intento, MOTIVO_CONFIRMANDO_TARJETA);
            }
        }
    }

    /**
     * Cierra como FALLIDO, en una transacción, un intento con tarjeta guardada cuyo cobro la pasarela no aceptó (no se
     * cobró nada). Igual que {@link #aplicarCobroDeTarjeta}, bloquea la fila y solo lo cambia si sigue PENDIENTE con el
     * mismo cobro provisional: si la confirmación ya lo resolvió, no lo toca.
     */
    @Transactional
    public PagoEnLinea marcarFallidoElCobroDeTarjeta(IntentoPagoId intentoId, String cobroProvisional, String motivo) {
        IntentoPago intento = intentos.buscarPorIdParaActualizar(intentoId)
                .orElseThrow(() -> RecursoNoEncontradoException.intentoPago(intentoId));
        if (!intento.estaPendiente() || !cobroProvisional.equals(intento.transaccionId())) {
            return PagoEnLinea.de(intento);
        }
        intento.marcarFallido(motivo, reloj.instant());
        intentos.guardar(intento);
        return PagoEnLinea.de(intento);
    }

    /**
     * Cierra como RECHAZADO, en una transacción, un intento cuya página de pago ya se cerró en la pasarela sin que se
     * pagara. Bloquea la fila y solo lo cambia si sigue PENDIENTE con el mismo cobro: si la confirmación o el
     * reconciliador ya lo resolvieron, no lo toca. La llama {@link ConfirmadorDeCobros#cerrarPagina} después de volver a
     * consultar los cobros.
     *
     * @param intentoId     intento de la página cerrada
     * @param transaccionId identificador de la página que se cerró
     * @return el intento como lo deja esta operación, o como ya estaba si otro camino lo resolvió antes
     */
    @Transactional
    public PagoEnLinea cerrarPaginaSinCobro(IntentoPagoId intentoId, String transaccionId) {
        IntentoPago intento = intentos.buscarPorIdParaActualizar(intentoId)
                .orElseThrow(() -> RecursoNoEncontradoException.intentoPago(intentoId));
        if (!intento.estaPendiente() || !transaccionId.equals(intento.transaccionId())) {
            return PagoEnLinea.de(intento);
        }
        intento.rechazar(MOTIVO_PAGINA_CERRADA, reloj.instant());
        intentos.guardar(intento);
        return PagoEnLinea.de(intento);
    }

    /**
     * El PENDIENTE de un intento con tarjeta guardada. Devuelve la respuesta de «en marcha» (sin cambiar nada) o, si el
     * intento hay que cerrarlo, lo rechaza y devuelve {@code null} para que el llamador lo guarde.
     */
    private Confirmado pendienteDeTarjeta(IntentoPago intento, ResultadoCobro resultado, Duration vigencia,
                                          Instant ahora) {
        if (resultado.motivo() != null && !resultado.motivo().isBlank()) {
            // La pasarela informó un fallo y no hay página donde reintentar: el intento termina aquí.
            intento.rechazar(resultado.motivo(), ahora);
            return null;
        }
        if (!intento.creadoEn().plus(vigencia).isBefore(ahora)) {
            return new Confirmado(PagoEnLinea.enMarcha(intento, MOTIVO_CONFIRMANDO_TARJETA), false);
        }
        intento.rechazar(MOTIVO_VENCIDO, ahora);
        return null;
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

    /**
     * Qué le dice el cliente a quien tiene un pago en marcha. Con efectivo y un plazo todavía vigente, hasta cuándo
     * puede pagar en el punto de pago; en cualquier otro caso, que espere la confirmación.
     */
    static String motivoEnProceso(ResultadoCobro resultado, Instant ahora) {
        Instant plazo = resultado.plazoEfectivo();
        if (plazo == null || !plazo.isAfter(ahora)) {
            return MOTIVO_EN_PROCESO;
        }
        // El texto ya termina en punto («m.»), por eso no se agrega otro.
        return "Tiene un pago en efectivo en curso. Puede pagarlo en una tienda hasta el " + formatearPlazo(plazo);
    }

    /**
     * El instante en hora de Bogotá y en español, por ejemplo «22 de diciembre a las 3:04 p. m.». El JDK separa
     * «p. m.» con espacios especiales (no separables); se cambian por espacios normales. Lo comparten el aviso del pago
     * en efectivo y el de la página de pago abierta.
     */
    static String formatearPlazo(Instant plazo) {
        return FORMATO_PLAZO.format(plazo).replaceAll("[\\u00A0\\u202F]", " ");
    }

    private static String motivoDeRechazo(ResultadoCobro resultado) {
        String motivo = resultado.motivo();
        return motivo == null || motivo.isBlank() ? MOTIVO_RECHAZADO : motivo;
    }
}
