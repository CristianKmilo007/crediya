package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;

/** Puerto de entrada: un analista rechaza una solicitud pendiente indicando el motivo. */
public interface RechazarSolicitudUseCase {

    Solicitud rechazar(SolicitudId id, String motivo);
}
