package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;

/** Puerto de entrada: un analista aprueba una solicitud pendiente. */
public interface AprobarSolicitudUseCase {

    Solicitud aprobar(SolicitudId id);
}
