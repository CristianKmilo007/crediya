package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.ListarSolicitudesPorEstadoUseCase;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.Solicitud;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: listar solicitudes por estado para el analista (solo lectura, la más antigua primero). */
public class ListarSolicitudesPorEstadoService implements ListarSolicitudesPorEstadoUseCase {

    private final SolicitudRepositoryPort repositorio;

    public ListarSolicitudesPorEstadoService(SolicitudRepositoryPort repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Solicitud> listar(EstadoSolicitud estado) {
        return repositorio.buscarPorEstado(estado);
    }
}
