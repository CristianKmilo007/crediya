package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import java.time.Clock;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: radicar una solicitud de crédito.
 *
 * <p>Orquesta: obtiene la tasa vigente, pide al dominio crear la solicitud (que valida las reglas)
 * y la guarda. La hora viene de un {@link Clock} inyectado para poder fijarla en las pruebas.
 */
public class RadicarSolicitudService implements RadicarSolicitudUseCase {

    private final SolicitudRepositoryPort repositorio;
    private final TasaVigentePort tasaVigente;
    private final Clock reloj;

    public RadicarSolicitudService(SolicitudRepositoryPort repositorio, TasaVigentePort tasaVigente, Clock reloj) {
        this.repositorio = repositorio;
        this.tasaVigente = tasaVigente;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public Solicitud radicar(ClienteId clienteId, Dinero monto, PlazoMeses plazo, Dinero ingresosMensuales) {
        Solicitud solicitud = Solicitud.radicar(SolicitudId.nuevo(), clienteId, monto, plazo, ingresosMensuales,
                tasaVigente.obtener(), reloj.instant());
        return repositorio.guardar(solicitud);
    }
}
