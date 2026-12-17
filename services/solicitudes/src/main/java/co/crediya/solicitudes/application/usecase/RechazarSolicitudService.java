package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.domain.RecursoNoEncontradoException;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import java.time.Clock;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: rechazar una solicitud pendiente. Misma transacción para guardar el cambio y registrar el evento. */
public class RechazarSolicitudService implements RechazarSolicitudUseCase {

    private final SolicitudRepositoryPort repositorio;
    private final PublicadorEventosPort publicador;
    private final Clock reloj;

    public RechazarSolicitudService(SolicitudRepositoryPort repositorio, PublicadorEventosPort publicador, Clock reloj) {
        this.repositorio = repositorio;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public Solicitud rechazar(SolicitudId id, String motivo) {
        Solicitud solicitud = repositorio.buscarPorId(id)
                .orElseThrow(() -> RecursoNoEncontradoException.solicitud(id));
        solicitud.rechazar(motivo, reloj.instant());
        Solicitud guardada = repositorio.guardar(solicitud);
        publicador.publicar(solicitud.extraerEventos());
        return guardada;
    }
}
