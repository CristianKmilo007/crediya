package co.crediya.solicitudes.application.port.out;

import co.crediya.solicitudes.domain.EventoSolicitud;
import java.util.List;

/**
 * Puerto de salida: publicar eventos de dominio para otros servicios.
 *
 * <p>Se invoca dentro de la misma transacción que guarda la solicitud. La implementación
 * (patrón "outbox transaccional") escribe los eventos en una tabla en esa transacción; un proceso aparte los envía
 * a RabbitMQ. Así nunca queda una solicitud aprobada sin su evento, ni un evento de algo que se deshizo.
 */
public interface PublicadorEventosPort {

    void publicar(List<EventoSolicitud> eventos);
}
