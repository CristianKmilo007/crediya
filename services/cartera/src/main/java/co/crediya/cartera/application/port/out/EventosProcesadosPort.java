package co.crediya.cartera.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Puerto de salida: registro de los eventos entrantes que ya se procesaron (tabla {@code eventos_procesados}).
 *
 * <p>RabbitMQ garantiza entrega "al menos una vez": un mismo evento puede llegar repetido. Para que procesarlo dos
 * veces no tenga efecto, el consumidor registra el {@code eventoId} en la MISMA transacción que hace el trabajo. Si
 * la transacción falla, el registro se deshace junto con el trabajo; si se confirma, el trabajo y el registro
 * quedan juntos. Es la contraparte "consumidor idempotente" del outbox del publicador.
 */
public interface EventosProcesadosPort {

    /**
     * Intenta registrar el evento como procesado.
     *
     * @return {@code true} si era la primera vez; {@code false} si el evento ya estaba registrado (repetido)
     */
    boolean registrar(UUID eventoId, Instant procesadoEn);
}
