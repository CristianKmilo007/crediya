package co.crediya.notificaciones.application.port.out;

import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import java.util.List;

/**
 * Puerto de salida: dónde se guardan las notificaciones. Lo implementa el adaptador de persistencia (PostgreSQL con
 * JPA); la capa de aplicación solo conoce esta interfaz. Es como un {@code Repository} de TypeORM definido como
 * interfaz propia del negocio.
 */
public interface NotificacionRepositoryPort {

    /**
     * Guarda la notificación si su {@code eventoId} no estaba registrado.
     *
     * <p>El contrato es que, cuando devuelve, la escritura ya está CONFIRMADA (commit) en la base de datos. El caso de uso
     * se apoya en eso: solo envía el SMS después de que este método vuelve con {@code true}.
     *
     * @return {@code true} si la fila se insertó (primera vez que llega el evento); {@code false} si el evento ya
     *         estaba registrado y no se hizo nada
     */
    boolean guardarSiNueva(Notificacion notificacion);

    /** Las notificaciones más recientes del cliente (por {@code ocurridoEn}), la más reciente primero. */
    List<Notificacion> masRecientesDe(ClienteId clienteId, int limite);
}
