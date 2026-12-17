package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.EventoCredito;
import java.util.List;

/**
 * Puerto de salida: publicar eventos de dominio para otros servicios.
 *
 * <p>Se invoca dentro de la misma transacción que guarda el crédito. La implementación
 * (patrón "outbox transaccional") escribe los eventos en una tabla en esa transacción; un proceso aparte los envía
 * a RabbitMQ. Así nunca queda un pago guardado sin su evento, ni un evento de algo que se deshizo.
 */
public interface PublicadorEventosPort {

    void publicar(List<EventoCredito> eventos);
}
