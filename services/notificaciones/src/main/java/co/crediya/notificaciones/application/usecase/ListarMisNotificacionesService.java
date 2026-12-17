package co.crediya.notificaciones.application.usecase;

import co.crediya.notificaciones.application.port.in.ListarMisNotificacionesUseCase;
import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import java.util.List;

/**
 * Caso de uso de consulta: las {@value ListarMisNotificacionesUseCase#LIMITE} notificaciones más recientes del cliente.
 *
 * <p>No necesita transacción propia: es una sola consulta de lectura que ejecuta el adaptador.
 */
public class ListarMisNotificacionesService implements ListarMisNotificacionesUseCase {

    private final NotificacionRepositoryPort repositorio;

    public ListarMisNotificacionesService(NotificacionRepositoryPort repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    public List<Notificacion> listar(ClienteId clienteId) {
        return repositorio.masRecientesDe(clienteId, LIMITE);
    }
}
