package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.SolicitudCobroConTarjeta;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Cuota;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.MetodoPagoIntento;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Caso de uso: pagar la siguiente cuota con una tarjeta guardada.
 *
 * <p>Flujo:
 * <ol>
 *   <li>Carga el crédito del cliente (de otro cliente responde 404) y valida que la cuota se pueda pagar, igual que el
 *       pago por la página.</li>
 *   <li>Busca el registro del cliente en la pasarela; sin él todavía no vio ninguna tarjeta y se responde 404
 *       TARJETA_NO_ENCONTRADA sin llamarla.</li>
 *   <li>Resuelve el intento pendiente de la cuota con la misma lógica del pago por la página
 *       ({@link IntentosPendientes}), con una diferencia: si tras confirmarlo sigue PENDIENTE con una página de pago
 *       abierta, la cierra en la pasarela, vuelve a consultar los cobros y, si nadie pagó, sigue con la tarjeta. Si la
 *       pasarela no permite cerrarla responde 409 PAGINA_DE_PAGO_ABIERTA, porque el cliente podría pagar dos
 *       veces.</li>
 *   <li>Comprueba que la tarjeta exista en el cliente de la pasarela (404 TARJETA_NO_ENCONTRADA si no).</li>
 *   <li>Vuelve a leer el crédito y a validar la cuota: otra petición pudo pagarla mientras tanto.</li>
 *   <li>Guarda un intento nuevo PENDIENTE con método {@code TARJETA_GUARDADA} y, en ese mismo guardado y ANTES de llamar
 *       a la pasarela, con un cobro provisional ({@link #PREFIJO_COBRO}). Así, si el proceso muere o la base de datos
 *       falla después de que Openpay cobró, el intento ya es visible para la confirmación y el reconciliador, que
 *       buscan el cobro por la referencia del intento ({@code order_id}) y no pierden el dinero. El índice único parcial
 *       impide dos pendientes de la misma cuota.</li>
 *   <li>Cobra, y aplica la respuesta con {@link AplicarResultadoCobroService#aplicarCobroDeTarjeta}: una transacción
 *       corta que bloquea la fila y solo cambia el intento si sigue PENDIENTE con el cobro provisional (mientras la
 *       llamada estaba en vuelo, la confirmación pudo aprobarlo, y esta petición no debe pisarlo con su copia vieja):
 *       <ul>
 *         <li>cobro completado: pone el cobro real y aplica el pago por el camino de siempre, una sola vez: APROBADO;</li>
 *         <li>cobro en marcha: pone el cobro real (y la URL del 3D Secure, si hay) y responde PENDIENTE;</li>
 *         <li>rechazo (el banco, o una tarjeta que ya no existe): el intento queda RECHAZADO con un motivo corto;</li>
 *         <li>resultado incierto (tiempo agotado, error de red o 5xx): Openpay pudo haber cobrado, así que el intento
 *             NUNCA se marca FALLIDO ni RECHAZADO. Sigue PENDIENTE con su cobro provisional.</li>
 *       </ul></li>
 * </ol>
 * Si aplicar la respuesta falla (por ejemplo, la base de datos), el intento conserva su cobro provisional, NO se marca
 * FALLIDO, se anota un aviso con el identificador del intento y el tipo del error, y se responde un pago en marcha
 * ({@link #MOTIVO_INCIERTO}): el reconciliador lo termina después.
 *
 * <p>Si la pasarela rechaza la solicitud por otro motivo (una solicitud mal formada, una llave inválida), no se cobró
 * nada: el intento queda FALLIDO (con el mismo bloqueo y la misma comprobación) y se responde 503, como en el pago por
 * la página.
 *
 * <p>Una segunda petición simultánea de la misma cuota encuentra el intento pendiente con su cobro, lo confirma con
 * Openpay y responde 200 (PENDIENTE «Estamos confirmando…», o el estado final): ya no recibe 409 PAGO_EN_CURSO, y nunca
 * crea un segundo cobro. Solo si las dos llegan a guardar su intento a la vez, la segunda recibe 409 PAGO_EN_CURSO por el
 * índice único.
 *
 * <p>Esta clase NO es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una
 * transacción de base de datos. Cada {@code guardar} del puerto es su propia transacción corta.
 */
public class PagarConTarjetaService implements PagarConTarjetaUseCase {

    private static final System.Logger LOG = System.getLogger(PagarConTarjetaService.class.getName());

    /** Mensaje del 404 cuando el cliente no tiene la tarjeta (o nunca guardó ninguna). */
    public static final String MENSAJE_TARJETA_NO_ENCONTRADA = "No se encontró la tarjeta.";
    /** Motivo cuando la pasarela no pudo cobrar y se sabe que no cobró nada. */
    static final String MOTIVO_PASARELA = "La pasarela no pudo crear el cobro";
    /** Motivo cuando el cobro está en marcha y no hay página de 3D Secure: el banco todavía confirma. */
    static final String MOTIVO_EN_MARCHA = AplicarResultadoCobroService.MOTIVO_EN_MARCHA_TARJETA;
    /** Motivo cuando no se supo el resultado del cobro. */
    static final String MOTIVO_INCIERTO = AplicarResultadoCobroService.MOTIVO_CONFIRMANDO_TARJETA;
    /**
     * Prefijo del identificador provisional de un cobro cuyo resultado no se supo. Sin un cobro registrado, ni la
     * confirmación ni el reconciliador tocan un intento; con este valor sí, y le preguntan a la pasarela por la
     * referencia del intento. Se concatena con el identificador del intento y cabe en la columna.
     */
    static final String PREFIJO_COBRO = "por-confirmar-";

    private final CreditoRepositoryPort creditos;
    private final IntentoPagoRepositoryPort intentos;
    private final ClientesDePasarela clientes;
    private final TarjetasPasarelaPort pasarela;
    private final IntentosPendientes pendientes;
    private final AplicarResultadoCobroService aplicador;
    private final Clock reloj;
    private final String urlRetornoBase;

    /**
     * @param urlRetornoBase        dirección pública del sitio; se le quita la barra final si la trae
     * @param esperaIntentoSinCobro tiempo que debe tener un intento pendiente sin cobro para poder reemplazarlo; debe
     *                              ser mayor que los tiempos de conexión y lectura de la pasarela
     * @param vigenciaIntento       cuánto tiempo vale un intento desde que se crea
     */
    public PagarConTarjetaService(CreditoRepositoryPort creditos, IntentoPagoRepositoryPort intentos,
                                  ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela,
                                  ConfirmadorDeCobros confirmador, AplicarResultadoCobroService aplicador, Clock reloj,
                                  String urlRetornoBase, Duration esperaIntentoSinCobro, Duration vigenciaIntento) {
        this.creditos = creditos;
        this.intentos = intentos;
        this.clientes = new ClientesDePasarela(clientes, pasarela, reloj);
        this.pasarela = pasarela;
        this.pendientes = new IntentosPendientes(intentos, confirmador, reloj, esperaIntentoSinCobro, vigenciaIntento);
        this.aplicador = aplicador;
        this.reloj = reloj;
        this.urlRetornoBase = urlRetornoBase.endsWith("/")
                ? urlRetornoBase.substring(0, urlRetornoBase.length() - 1) : urlRetornoBase;
    }

    @Override
    public PagoEnLinea pagar(CreditoId creditoId, ClienteId clienteId, int numeroCuota, String tarjetaId,
                             String deviceSessionId) {
        // Se valida al comienzo para rechazar la petición sin llamar a la pasarela.
        cuotaPorPagar(creditoId, clienteId, numeroCuota);

        String clientePasarelaId = clientes.buscar(clienteId).orElseThrow(PagarConTarjetaService::tarjetaNoEncontrada);

        Optional<PagoEnLinea> existente = pendientes.resolver(creditoId, numeroCuota, true);
        if (existente.isPresent()) {
            return existente.get();
        }

        // La tarjeta se busca en el cliente de la pasarela: nunca se cobra una tarjeta que no sea de este cliente.
        pasarela.buscarTarjeta(clientePasarelaId, tarjetaId).orElseThrow(PagarConTarjetaService::tarjetaNoEncontrada);

        // Segunda lectura, justo antes de crear el intento: resolver el intento anterior (sobre todo, cerrar una página)
        // toma varias llamadas HTTP, y otra petición pudo pagar la cuota mientras tanto. Sin esta comprobación la
        // tarjeta se cobraría dos veces por la misma cuota.
        Cuota cuota = cuotaPorPagar(creditoId, clienteId, numeroCuota);

        Instant ahora = reloj.instant();
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), creditoId, clienteId, numeroCuota,
                cuota.valor(), pasarela.nombre(), MetodoPagoIntento.TARJETA_GUARDADA, ahora);
        // El cobro provisional se registra ANTES de llamar a la pasarela, en el mismo guardado: así, pase lo que pase
        // después de que Openpay cobre, el intento ya es visible para la confirmación y el reconciliador.
        String cobroProvisional = PREFIJO_COBRO + intento.id();
        intento.registrarCobroDeTarjeta(cobroProvisional, null, ahora);
        intentos.guardar(intento);

        ResultadoCobroConTarjeta resultado;
        try {
            resultado = pasarela.cobrarConTarjeta(clientePasarelaId, new SolicitudCobroConTarjeta(intento.id(),
                    cuota.valor(), IniciarPagoEnLineaService.descripcion(creditoId, numeroCuota), tarjetaId,
                    deviceSessionId, urlRetornoBase + "/creditos/pagos/" + intento.id()));
        } catch (PasarelaNoDisponibleException e) {
            // Aquí la pasarela dijo que no cobró nada (una solicitud que no aceptó): el cliente puede reintentar.
            try {
                aplicador.marcarFallidoElCobroDeTarjeta(intento.id(), cobroProvisional, MOTIVO_PASARELA);
            } catch (RuntimeException secundaria) {
                // El error útil para el cliente es el de la pasarela; el fallo al registrarlo queda como suprimido. El
                // intento sigue con su cobro provisional y el reconciliador lo cierra.
                e.addSuppressed(secundaria);
            }
            throw e;
        }
        try {
            return aplicador.aplicarCobroDeTarjeta(intento.id(), cobroProvisional, resultado);
        } catch (RuntimeException e) {
            // Openpay ya respondió y no se pudo registrar la respuesta (por ejemplo, falló la base de datos). Pudo haber
            // cobrado: el intento NO se marca FALLIDO y conserva su cobro provisional para que el reconciliador lo
            // termine. Solo el identificador y el tipo del error: ningún dato del cliente ni de la pasarela.
            LOG.log(System.Logger.Level.WARNING,
                    "No se pudo registrar la respuesta de la pasarela al intento de pago {0}: {1}. "
                            + "El reconciliador lo termina.", intento.id(), e.getClass().getSimpleName());
            return PagoEnLinea.enMarcha(intento, MOTIVO_INCIERTO);
        }
    }

    /** La cuota que el cliente quiere pagar, leída ahora: el crédito tiene que ser suyo y la cuota, pagable. */
    private Cuota cuotaPorPagar(CreditoId creditoId, ClienteId clienteId, int numeroCuota) {
        Credito credito = creditos.buscarPorId(creditoId)
                .filter(c -> c.clienteId().equals(clienteId))
                .orElseThrow(() -> RecursoNoEncontradoException.credito(creditoId));
        return credito.validarPago(numeroCuota);
    }

    private static RecursoNoEncontradoException tarjetaNoEncontrada() {
        return new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA, MENSAJE_TARJETA_NO_ENCONTRADA);
    }
}
