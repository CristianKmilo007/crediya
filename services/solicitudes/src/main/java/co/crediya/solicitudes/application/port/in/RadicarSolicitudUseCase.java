package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Solicitud;

/** Puerto de entrada: un cliente radica (presenta) una solicitud de crédito. */
public interface RadicarSolicitudUseCase {

    Solicitud radicar(ClienteId clienteId, Dinero monto, PlazoMeses plazo, Dinero ingresosMensuales);
}
