package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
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
 *   <li>Busca al cliente en la pasarela; si nunca guardó una tarjeta no existe y se responde 404
 *       TARJETA_NO_ENCONTRADA sin llamarla.</li>
 *   <li>Resuelve el intento pendiente de la cuota con la misma lógica del pago por la página
 *       ({@link IntentosPendientes}), con una diferencia: si tras confirmarlo sigue PENDIENTE con URL (una página de pago
 *       abierta, o un 3D Secure pendiente) responde 409 PAGINA_DE_PAGO_ABIERTA, porque Openpay no permite cerrar esa
 *       página y el cliente podría pagar dos veces.</li>
 *   <li>Comprueba que la tarjeta exista en el cliente de la pasarela (404 TARJETA_NO_ENCONTRADA si no).</li>
 *   <li>Guarda un intento nuevo PENDIENTE con método {@code TARJETA_GUARDADA} (el índice único parcial impide dos
 *       pendientes de la misma cuota: la segunda petición simultánea recibe 409 PAGO_EN_CURSO) y cobra.</li>
 *   <li>Según la respuesta:
 *       <ul>
 *         <li>cobro completado: registra el cobro y aplica el pago por el camino de siempre
 *             ({@link AplicarResultadoCobroService}, con bloqueo de la fila): APROBADO;</li>
 *         <li>cobro en marcha: registra el cobro (y la URL del 3D Secure, si hay) y responde PENDIENTE;</li>
 *         <li>rechazo (el banco, o una tarjeta que ya no existe): el intento queda RECHAZADO con un motivo corto;</li>
 *         <li>resultado incierto (tiempo agotado, error de red o 5xx): Openpay pudo haber cobrado, así que el intento
 *             NUNCA se marca FALLIDO ni RECHAZADO. Queda PENDIENTE con un cobro provisional ({@link #PREFIJO_COBRO}),
 *             que es lo que necesitan la confirmación y el reconciliador para ocuparse de él: ambos buscan los cobros
 *             por la referencia del intento ({@code order_id}), no por ese valor.</li>
 *       </ul></li>
 * </ol>
 * Si la pasarela rechaza la solicitud por otro motivo (una solicitud mal formada, una llave inválida), no se cobró
 * nada: el intento queda FALLIDO y se responde 503, como en el pago por la página.
 *
 * <p>Esta clase NO es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una
 * transacción de base de datos. Cada {@code guardar} del puerto es su propia transacción corta.
 */
public class PagarConTarjetaService implements PagarConTarjetaUseCase {

    /** Mensaje del 404 cuando el cliente no tiene la tarjeta (o nunca guardó ninguna). */
    public static final String MENSAJE_TARJETA_NO_ENCONTRADA = "No se encontró la tarjeta.";
    /** Motivo cuando la pasarela no pudo cobrar y se sabe que no cobró nada. */
    static final String MOTIVO_PASARELA = "La pasarela no pudo crear el cobro";
    /** Motivo cuando el cobro está en marcha y no hay página de 3D Secure: el banco todavía confirma. */
    static final String MOTIVO_EN_MARCHA = "Openpay está confirmando el pago con su banco. Espere unos minutos y vuelva a consultar.";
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
    private final Duration vigenciaIntento;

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
        this.vigenciaIntento = vigenciaIntento;
        this.urlRetornoBase = urlRetornoBase.endsWith("/")
                ? urlRetornoBase.substring(0, urlRetornoBase.length() - 1) : urlRetornoBase;
    }

    @Override
    public PagoEnLinea pagar(CreditoId creditoId, ClienteId clienteId, int numeroCuota, String tarjetaId,
                             String deviceSessionId) {
        Credito credito = creditos.buscarPorId(creditoId)
                .filter(c -> c.clienteId().equals(clienteId))
                .orElseThrow(() -> RecursoNoEncontradoException.credito(creditoId));
        Cuota cuota = credito.validarPago(numeroCuota);

        String clientePasarelaId = clientes.buscar(clienteId).orElseThrow(PagarConTarjetaService::tarjetaNoEncontrada);

        Optional<PagoEnLinea> existente = pendientes.resolver(creditoId, numeroCuota, true);
        if (existente.isPresent()) {
            return existente.get();
        }

        // La tarjeta se busca en el cliente de la pasarela: nunca se cobra una tarjeta que no sea de este cliente.
        pasarela.buscarTarjeta(clientePasarelaId, tarjetaId).orElseThrow(PagarConTarjetaService::tarjetaNoEncontrada);

        Instant ahora = reloj.instant();
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), creditoId, clienteId, numeroCuota,
                cuota.valor(), pasarela.nombre(), MetodoPagoIntento.TARJETA_GUARDADA, ahora);
        intentos.guardar(intento);

        ResultadoCobroConTarjeta resultado;
        try {
            resultado = pasarela.cobrarConTarjeta(clientePasarelaId, new SolicitudCobroConTarjeta(intento.id(),
                    cuota.valor(), IniciarPagoEnLineaService.descripcion(creditoId, numeroCuota), tarjetaId,
                    deviceSessionId, urlRetornoBase + "/creditos/pagos/" + intento.id()));
        } catch (PasarelaNoDisponibleException e) {
            // Aquí la pasarela dijo que no cobró nada (una solicitud que no aceptó): el cliente puede reintentar.
            try {
                intento.marcarFallido(MOTIVO_PASARELA, reloj.instant());
                intentos.guardar(intento);
            } catch (RuntimeException secundaria) {
                // El error útil para el cliente es el de la pasarela; el fallo al registrarlo queda como suprimido.
                e.addSuppressed(secundaria);
            }
            throw e;
        }
        return aplicar(intento, resultado);
    }

    /** Registra en el intento lo que respondió la pasarela y arma la respuesta. */
    private PagoEnLinea aplicar(IntentoPago intento, ResultadoCobroConTarjeta resultado) {
        String transaccionId = resultado.transaccionId() != null ? resultado.transaccionId()
                : PREFIJO_COBRO + intento.id();
        switch (resultado.resultado()) {
            case COMPLETADO -> {
                intento.registrarCobroDeTarjeta(transaccionId, null, reloj.instant());
                intentos.guardar(intento);
                // El pago se aplica por el camino de siempre: transacción corta, fila bloqueada, una sola vez.
                return aplicador.aplicar(intento.id(), transaccionId, new ResultadoCobro(EstadoCobro.APROBADO, null),
                        vigenciaIntento).pago();
            }
            case EN_CURSO -> {
                intento.registrarCobroDeTarjeta(transaccionId, resultado.urlPago(), reloj.instant());
                intentos.guardar(intento);
                // Con URL, el banco pide 3D Secure: se envía al cliente allí. Sin URL, el banco todavía confirma.
                return resultado.urlPago() != null ? PagoEnLinea.de(intento)
                        : PagoEnLinea.enMarcha(intento, MOTIVO_EN_MARCHA);
            }
            case RECHAZADO -> {
                intento.rechazar(resultado.motivo(), reloj.instant());
                intentos.guardar(intento);
                return PagoEnLinea.de(intento);
            }
            default -> {
                // INCIERTO: Openpay pudo haber cobrado. El intento se deja PENDIENTE con un cobro registrado para que la
                // confirmación y el reconciliador le pregunten a la pasarela (por la referencia del intento).
                intento.registrarCobroDeTarjeta(transaccionId, null, reloj.instant());
                intentos.guardar(intento);
                return PagoEnLinea.enMarcha(intento, MOTIVO_INCIERTO);
            }
        }
    }

    private static RecursoNoEncontradoException tarjetaNoEncontrada() {
        return new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA, MENSAJE_TARJETA_NO_ENCONTRADA);
    }
}
