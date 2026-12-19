package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.Solicitud;
import java.util.List;

/** Puerto de entrada: un analista lista las solicitudes de un estado, la más antigua primero (orden de atención). */
public interface ListarSolicitudesPorEstadoUseCase {

    List<Solicitud> listar(EstadoSolicitud estado);
}
