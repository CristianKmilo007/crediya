package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import java.time.Duration;

/**
 * Confirma un intento de pago pendiente con la pasarela. Lo comparten los tres caminos que llevan a aplicar un pago: la
 * página de retorno del cliente, el inicio de un pago nuevo de la misma cuota y el reconciliador programado.
 *
 * <p>No es transaccional: la consulta HTTP a la pasarela ocurre fuera de cualquier transacción, y el resultado se aplica
 * después en {@link AplicarResultadoCobroService}, que sí lo es. Esta clase no comprueba de quién es el intento: eso
 * lo decide cada caso de uso (el cliente solo ve los suyos; el reconciliador es una tarea del sistema).
 */
public class ConfirmadorDeCobros {

    private final PasarelaPagosPort pasarela;
    private final AplicarResultadoCobroService aplicador;
    private final Duration vigenciaIntento;

    /**
     * @param vigenciaIntento cuánto puede esperar un intento pendiente antes de darlo por vencido
     */
    public ConfirmadorDeCobros(PasarelaPagosPort pasarela, AplicarResultadoCobroService aplicador,
                               Duration vigenciaIntento) {
        this.pasarela = pasarela;
        this.aplicador = aplicador;
        this.vigenciaIntento = vigenciaIntento;
    }

    /**
     * Si el intento está PENDIENTE y ya tiene página de pago, consulta a la pasarela cómo va el pago (por la referencia
     * del intento, que sirve también para los intentos más antiguos) y aplica el resultado. Cualquier otro intento
     * (terminado, o pendiente sin página de pago) se devuelve tal cual, sin llamar a la pasarela.
     *
     * @throws PasarelaNoDisponibleException si no se pudo consultar el cobro; el intento queda sin cambios
     */
    public Confirmado confirmar(IntentoPago intento) {
        if (!intento.estaPendiente() || !intento.tieneCobro()) {
            return new Confirmado(PagoEnLinea.de(intento), false);
        }
        String transaccionId = intento.transaccionId();
        ResultadoCobro resultado = pasarela.consultarCobro(intento.id());
        return aplicador.aplicar(intento.id(), transaccionId, resultado, vigenciaIntento);
    }

    /**
     * Cierra la página de pago de un intento pendiente, para que el cliente pueda pagar la cuota de otra forma. Como
     * {@link #confirmar}, no es transaccional porque hace llamadas HTTP. El orden importa:
     * <ol>
     *   <li>cierra la página en la pasarela;</li>
     *   <li>vuelve a consultar los cobros con {@link #confirmar}: con la página cerrada ya no puede empezar un cobro
     *       nuevo, así que un pago que haya entrado justo antes del cierre se ve ahora. Consultar antes de cerrar
     *       dejaría un hueco en el que el cliente podría pagar sin que se viera;</li>
     *   <li>solo si la página quedó cerrada y el intento sigue PENDIENTE con URL (no hubo pago), lo cierra con
     *       {@link AplicarResultadoCobroService#cerrarPaginaSinCobro}. En cualquier otro caso devuelve lo que dijo la
     *       consulta.</li>
     * </ol>
     *
     * @param intento intento pendiente con página de pago
     * @return cómo quedó el intento; si sigue PENDIENTE con URL, la pasarela no permitió cerrar la página
     * @throws PasarelaNoDisponibleException si no se pudo cerrar la página o consultar los cobros; el intento queda sin
     *                                       cambios
     */
    public PagoEnLinea cerrarPagina(IntentoPago intento) {
        String transaccionId = intento.transaccionId();
        boolean cerrada = pasarela.cerrarPagina(transaccionId);
        PagoEnLinea pago = confirmar(intento).pago();
        if (cerrada && pago.estado() == EstadoIntentoPago.PENDIENTE && pago.urlPago() != null) {
            return aplicador.cerrarPaginaSinCobro(intento.id(), transaccionId);
        }
        return pago;
    }
}
