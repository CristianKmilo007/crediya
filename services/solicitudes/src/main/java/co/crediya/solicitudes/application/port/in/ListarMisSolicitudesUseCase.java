package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Solicitud;
import java.util.List;

/** Puerto de entrada: un cliente consulta sus propias solicitudes, la más reciente primero. */
public interface ListarMisSolicitudesUseCase {

    List<Solicitud> listar(ClienteId clienteId);
}
