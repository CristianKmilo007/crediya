package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.MetodoPagoIntento;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * Qué hacer con el intento PENDIENTE que una cuota ya tiene cuando el cliente empieza a pagar otra vez. Lo comparten el
 * pago por la página de la pasarela ({@link IniciarPagoEnLineaService}) y el pago con una tarjeta guardada
 * ({@link PagarConTarjetaService}), para que los dos traten igual a un intento abandonado, en marcha o ya pagado.
 *
 * <p>Si el intento ya tiene cobro, antes de reutilizarlo se lo confirma con la pasarela (la consulta ocurre fuera de toda
 * transacción, por {@link ConfirmadorDeCobros}):
 * <ul>
 *   <li>APROBADO o PENDIENTE: ya está pagado o sigue vigente, y se devuelve tal cual;</li>
 *   <li>RECHAZADO (por la pasarela o por vencimiento): el cliente puede empezar de nuevo, y no se devuelve nada.</li>
 * </ul>
 * El pago con tarjeta guardada no reutiliza una página de pago abierta: la cierra en la pasarela (véase
 * {@link ConfirmadorDeCobros#cerrarPagina}) y sigue. Solo si la pasarela no permite cerrarla responde 409
 * PAGINA_DE_PAGO_ABIERTA.
 *
 * <p>Si el intento no tiene cobro, hay dos casos: si es reciente, otra petición puede estar esperando a la pasarela en
 * ese mismo momento, así que se responde 409 PAGO_EN_CURSO sin tocarlo; si ya pasó la espera, el servicio se interrumpió
 * a medias, y se lo marca FALLIDO para empezar de nuevo.
 *
 * <p>No es transaccional: cada {@code guardar} del puerto es su propia transacción corta, y la consulta a la pasarela
 * nunca queda dentro de una transacción.
 */
class IntentosPendientes {

    /** Razón con la que se cierra un intento pendiente que nunca llegó a tener cobro en la pasarela. */
    static final String MOTIVO_INTERRUMPIDO = "El intento anterior se interrumpió antes de crear el cobro";
    /** Mensaje de 409 PAGO_EN_CURSO cuando otra petición todavía está preparando el pago de la misma cuota. */
    static final String MENSAJE_PAGO_EN_CURSO =
            "Ya se está preparando un pago para esta cuota. Intente de nuevo en unos segundos.";

    private final IntentoPagoRepositoryPort intentos;
    private final ConfirmadorDeCobros confirmador;
    private final Clock reloj;
    private final Duration esperaIntentoSinCobro;
    private final Duration vigenciaIntento;

    /**
     * @param esperaIntentoSinCobro tiempo que debe tener un intento pendiente sin cobro para poder reemplazarlo
     * @param vigenciaIntento       cuánto dura un intento desde que se crea; solo se usa para decirle al cliente hasta
     *                              cuándo está abierta una página de pago
     */
    IntentosPendientes(IntentoPagoRepositoryPort intentos, ConfirmadorDeCobros confirmador, Clock reloj,
                       Duration esperaIntentoSinCobro, Duration vigenciaIntento) {
        this.intentos = intentos;
        this.confirmador = confirmador;
        this.reloj = reloj;
        this.esperaIntentoSinCobro = esperaIntentoSinCobro;
        this.vigenciaIntento = vigenciaIntento;
    }

    /**
     * Resuelve el intento pendiente de la cuota, si lo hay.
     *
     * @param cerrarPaginaAbierta si es verdadero (pago con tarjeta guardada), un intento de la página de pago que tras
     *                            confirmarlo sigue PENDIENTE <b>con URL</b> se cierra en la pasarela, para que el cliente
     *                            no pueda pagar dos veces. Si no se puede cerrar, responde 409
     *                            {@code PAGINA_DE_PAGO_ABIERTA}. Si es falso (pago por la página), ese intento se
     *                            reutiliza con su URL
     * @return lo que hay que responder, o vacío si no hay intento pendiente o se cerró y se puede empezar de nuevo
     * @throws ConflictoDeEstadoException PAGO_EN_CURSO o PAGINA_DE_PAGO_ABIERTA, como se explicó
     */
    Optional<PagoEnLinea> resolver(CreditoId creditoId, int numeroCuota, boolean cerrarPaginaAbierta) {
        Optional<IntentoPago> pendiente = intentos.buscarPendiente(creditoId, numeroCuota);
        if (pendiente.isEmpty()) {
            return Optional.empty();
        }
        IntentoPago existente = pendiente.get();
        if (existente.tieneCobro()) {
            // Repetición (doble clic, recarga, otra pestaña, o el cliente que no volvió de la pasarela): antes de
            // reutilizar el cobro se le pregunta a la pasarela cómo va. Si falla, se propaga el 503 sin cambios.
            PagoEnLinea actual = confirmador.confirmar(existente).pago();
            if (cerrarPaginaAbierta && estaAbierta(actual) && existente.metodoPago() == MetodoPagoIntento.PAGINA) {
                // Solo se cierran páginas de pago. Tras el cierre se sabe si entró un pago de último momento.
                actual = confirmador.cerrarPagina(existente);
                if (estaAbierta(actual)) {
                    throw paginaNoCerrada(existente);
                }
            }
            if (actual.estado() == EstadoIntentoPago.PENDIENTE || actual.estado() == EstadoIntentoPago.APROBADO) {
                // PENDIENTE: sigue vigente. Con URL se reutiliza la página; sin URL hay un pago en marcha y el
                // motivo explica por qué no se crea otra página.
                // APROBADO: ya se cobró y se aplicó, no hay nada más que pagar (sin URL de pago).
                return Optional.of(actual);
            }
            // RECHAZADO (por la pasarela, por vencimiento o porque se cerró la página): el cliente puede empezar de nuevo.
            return Optional.empty();
        }
        if (!existente.puedeReclamarse(reloj.instant(), esperaIntentoSinCobro)) {
            // Es reciente: otra petición lo creó y puede seguir esperando a la pasarela. Reemplazarlo dejaría
            // un cobro sin ningún intento que lo registre, así que se pide reintentar en unos segundos.
            throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_CURSO, MENSAJE_PAGO_EN_CURSO);
        }
        existente.marcarFallido(MOTIVO_INTERRUMPIDO, reloj.instant());
        intentos.guardar(existente);
        return Optional.empty();
    }

    /** Si el pago sigue pendiente y con URL, es decir, si el cliente todavía puede pagar en esa dirección. */
    private static boolean estaAbierta(PagoEnLinea pago) {
        return pago.estado() == EstadoIntentoPago.PENDIENTE && pago.urlPago() != null;
    }

    /**
     * El 409 de la página de pago que no se pudo cerrar, con el plazo en que vence: la creación del intento más su
     * vigencia.
     */
    private ConflictoDeEstadoException paginaNoCerrada(IntentoPago existente) {
        // El plazo ya termina en punto («m.»), por eso no se agrega otro.
        String plazo = AplicarResultadoCobroService.formatearPlazo(existente.creadoEn().plus(vigenciaIntento));
        return new ConflictoDeEstadoException(CodigoError.PAGINA_DE_PAGO_ABIERTA,
                "Openpay no permitió cerrar la página de pago que esta cuota tiene abierta. Elija «Otro medio de pago» "
                        + "para terminar el pago allí, o intente de nuevo después del " + plazo);
    }
}
