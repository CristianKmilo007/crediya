package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.CobroCreado;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.Pagador;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.SolicitudCobro;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Cuota;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Caso de uso: empezar a pagar una cuota por la pasarela en línea.
 *
 * <p>Flujo:
 * <ol>
 *   <li>Carga el crédito del cliente (de otro cliente responde 404) y valida que la cuota se pueda pagar
 *       ({@link Credito#validarPago}); sin esa validación se cobraría una cuota que luego no se podría aplicar.</li>
 *   <li>Si la cuota ya tiene un intento PENDIENTE con cobro, antes de reutilizarlo lo confirma con la pasarela (la
 *       consulta ocurre fuera de toda transacción, por {@link ConfirmadorDeCobros}):
 *       <ul>
 *         <li>cobro completado: se aplica el pago, el intento queda APROBADO y se responde con él, sin URL de pago;</li>
 *         <li>cobro rechazado: el intento queda RECHAZADO y se sigue con un intento y un cobro nuevos;</li>
 *         <li>sin pago todavía y más joven que la vigencia: se reutiliza el intento y su URL, sin crear otra página;</li>
 *         <li>sin pago todavía y más viejo que la vigencia: el intento se da por vencido (RECHAZADO) y se sigue con uno
 *             nuevo;</li>
 *         <li>pago en marcha (el banco confirma, o efectivo por pagar en una tienda): se responde PENDIENTE sin URL y con
 *             un motivo que lo explica, sin crear nada nuevo, para que el cliente no pague dos veces;</li>
 *         <li>pasarela no disponible: se responde 503 y no se cambia nada.</li>
 *       </ul>
 *       Si el intento pendiente no tiene cobro, hay dos casos: si es reciente (se creó hace menos que la espera
 *       configurada), otra petición puede estar esperando a la pasarela en ese mismo momento, así que se responde 409
 *       PAGO_EN_CURSO sin tocarlo ni llamar a la pasarela; si ya pasó la espera, el servicio se interrumpió a medias, y
 *       se lo marca FALLIDO y se sigue.</li>
 *   <li>Guarda un intento nuevo PENDIENTE. El índice único parcial de la base de datos impide dos intentos pendientes
 *       de la misma cuota: la segunda petición simultánea recibe 409 PAGO_EN_CURSO.</li>
 *   <li>Crea la página de pago en la pasarela, que se cierra al cumplirse la vigencia del intento y que admite pagar en
 *       efectivo hasta el plazo configurado. Si falla, marca el intento FALLIDO (el cliente puede reintentar) y relanza el
 *       error. Si además falla el registro de ese estado, el error que se lanza sigue siendo el de la pasarela y el otro
 *       se adjunta como suprimido.</li>
 *   <li>Registra en el intento la página de pago y su URL, y la devuelve.</li>
 * </ol>
 *
 * <p>Esta clase NO es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una
 * transacción de base de datos (mantendría una conexión ocupada mientras se espera a un tercero). Cada
 * {@code guardar} del puerto es su propia transacción corta, y el estado queda siempre consistente entre una y otra.
 */
public class IniciarPagoEnLineaService implements IniciarPagoEnLineaUseCase {

    /** Razón con la que se cierra un intento pendiente que nunca llegó a tener cobro en la pasarela. */
    static final String MOTIVO_INTERRUMPIDO = "El intento anterior se interrumpió antes de crear el cobro";
    /** Razón cuando la pasarela no pudo crear el cobro. */
    static final String MOTIVO_PASARELA = "La pasarela no pudo crear el cobro";
    /** Mensaje de 409 PAGO_EN_CURSO cuando otra petición todavía está preparando el pago de la misma cuota. */
    static final String MENSAJE_PAGO_EN_CURSO =
            "Ya se está preparando un pago para esta cuota. Intente de nuevo en unos segundos.";

    private final CreditoRepositoryPort creditos;
    private final IntentoPagoRepositoryPort intentos;
    private final PasarelaPagosPort pasarela;
    private final Clock reloj;
    private final ConfirmadorDeCobros confirmador;
    private final String urlRetornoBase;
    private final Duration esperaIntentoSinCobro;
    private final Duration vigenciaIntento;
    private final Duration vigenciaPagoEfectivo;

    /**
     * @param confirmador           confirma con la pasarela un intento pendiente que ya tiene cobro, antes de reutilizarlo
     * @param urlRetornoBase        dirección pública del sitio; se le quita la barra final si la trae
     * @param esperaIntentoSinCobro tiempo que debe tener un intento pendiente sin cobro para poder reemplazarlo; debe
     *                              ser mayor que los tiempos de conexión y lectura de la pasarela
     * @param vigenciaIntento       cuánto tiempo queda abierta la página de pago desde que se crea el intento
     * @param vigenciaPagoEfectivo  plazo, desde que se crea el intento, para pagar en efectivo en un punto de pago
     */
    public IniciarPagoEnLineaService(CreditoRepositoryPort creditos, IntentoPagoRepositoryPort intentos,
                                     PasarelaPagosPort pasarela, Clock reloj, ConfirmadorDeCobros confirmador,
                                     String urlRetornoBase, Duration esperaIntentoSinCobro,
                                     Duration vigenciaIntento, Duration vigenciaPagoEfectivo) {
        this.creditos = creditos;
        this.intentos = intentos;
        this.pasarela = pasarela;
        this.reloj = reloj;
        this.confirmador = confirmador;
        this.esperaIntentoSinCobro = esperaIntentoSinCobro;
        this.vigenciaIntento = vigenciaIntento;
        this.vigenciaPagoEfectivo = vigenciaPagoEfectivo;
        this.urlRetornoBase = urlRetornoBase.endsWith("/")
                ? urlRetornoBase.substring(0, urlRetornoBase.length() - 1) : urlRetornoBase;
    }

    @Override
    public PagoEnLinea iniciar(CreditoId creditoId, ClienteId clienteId, String nombreCliente, int numeroCuota) {
        Credito credito = creditos.buscarPorId(creditoId)
                .filter(c -> c.clienteId().equals(clienteId))
                .orElseThrow(() -> RecursoNoEncontradoException.credito(creditoId));
        Cuota cuota = credito.validarPago(numeroCuota);

        Optional<IntentoPago> pendiente = intentos.buscarPendiente(creditoId, numeroCuota);
        if (pendiente.isPresent()) {
            IntentoPago existente = pendiente.get();
            if (existente.tieneCobro()) {
                // Repetición (doble clic, recarga, otra pestaña, o el cliente que no volvió de la pasarela): antes de
                // reutilizar el cobro se le pregunta a la pasarela cómo va. Si falla, se propaga el 503 sin cambios.
                PagoEnLinea actual = confirmador.confirmar(existente).pago();
                if (actual.estado() == EstadoIntentoPago.PENDIENTE || actual.estado() == EstadoIntentoPago.APROBADO) {
                    // PENDIENTE: sigue vigente. Con URL se reutiliza la página; sin URL hay un pago en marcha y el
                    // motivo explica por qué no se crea otra página.
                    // APROBADO: ya se cobró y se aplicó, no hay nada más que pagar (sin URL de pago).
                    return actual;
                }
                // RECHAZADO (por la pasarela o por vencimiento): el cliente puede empezar de nuevo, abajo.
            } else {
                if (!existente.puedeReclamarse(reloj.instant(), esperaIntentoSinCobro)) {
                    // Es reciente: otra petición lo creó y puede seguir esperando a la pasarela. Reemplazarlo dejaría
                    // un cobro sin ningún intento que lo registre, así que se pide reintentar en unos segundos.
                    throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_CURSO, MENSAJE_PAGO_EN_CURSO);
                }
                existente.marcarFallido(MOTIVO_INTERRUMPIDO, reloj.instant());
                intentos.guardar(existente);
            }
        }

        Instant ahora = reloj.instant();
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), creditoId, clienteId, numeroCuota,
                cuota.valor(), pasarela.nombre(), ahora);
        intentos.guardar(intento);

        CobroCreado cobro;
        try {
            cobro = pasarela.crearCobro(new SolicitudCobro(intento.id(), cuota.valor(), descripcion(creditoId, numeroCuota),
                    new Pagador(clienteId, nombreCliente), urlRetornoBase + "/creditos/pagos/" + intento.id(),
                    ahora.plus(vigenciaIntento), ahora.plus(vigenciaPagoEfectivo)));
        } catch (PasarelaNoDisponibleException e) {
            try {
                intento.marcarFallido(MOTIVO_PASARELA, reloj.instant());
                intentos.guardar(intento);
            } catch (RuntimeException secundaria) {
                // El error útil para el cliente es el de la pasarela; el fallo al registrarlo queda como suprimido.
                e.addSuppressed(secundaria);
            }
            throw e;
        }

        intento.registrarCobro(cobro.transaccionId(), cobro.urlPago(), reloj.instant());
        intentos.guardar(intento);
        return PagoEnLinea.de(intento);
    }

    /** Texto que verá el cliente en el formulario de pago: la cuota y los primeros 8 caracteres del crédito. */
    private static String descripcion(CreditoId creditoId, int numeroCuota) {
        String corto = creditoId.valor().toString().substring(0, 8);
        return "CrediYa - cuota " + numeroCuota + " del crédito " + corto;
    }
}
