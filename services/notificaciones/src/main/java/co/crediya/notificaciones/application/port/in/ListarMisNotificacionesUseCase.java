package co.crediya.notificaciones.application.port.in;

import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import java.util.List;

/** Puerto de entrada: las notificaciones más recientes del cliente autenticado. */
public interface ListarMisNotificacionesUseCase {

    /** Cuántas notificaciones devuelve como máximo la consulta. */
    int LIMITE = 100;

    /**
     * Devuelve como máximo {@link #LIMITE} notificaciones del cliente, la más reciente primero (por el instante en que
     * ocurrió el hecho). Un cliente solo ve las suyas: el identificador sale del token, nunca de un parámetro.
     */
    List<Notificacion> listar(ClienteId clienteId);
}
