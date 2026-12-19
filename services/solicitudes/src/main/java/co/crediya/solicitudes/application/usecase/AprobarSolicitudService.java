package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.domain.RecursoNoEncontradoException;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import java.time.Clock;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: aprobar una solicitud.
 *
 * <p>Cargar, aprobar, guardar y registrar el evento ocurren en una sola transacción
 * ({@code @Transactional}): o se guardan los dos cambios o ninguno. Si dos analistas aprueban
 * a la vez, el bloqueo optimista de la base de datos hace fallar al segundo (409).
 */
public class AprobarSolicitudService implements AprobarSolicitudUseCase {

    private final SolicitudRepositoryPort repositorio;
    private final PublicadorEventosPort publicador;
    private final Clock reloj;

    public AprobarSolicitudService(SolicitudRepositoryPort repositorio, PublicadorEventosPort publicador, Clock reloj) {
        this.repositorio = repositorio;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public Solicitud aprobar(SolicitudId id) {
        Solicitud solicitud = repositorio.buscarPorId(id)
                .orElseThrow(() -> RecursoNoEncontradoException.solicitud(id));
        solicitud.aprobar(reloj.instant());
        Solicitud guardada = repositorio.guardar(solicitud);
        publicador.publicar(solicitud.extraerEventos());
        return guardada;
    }
}
