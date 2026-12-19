package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.ListarMisSolicitudesUseCase;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Solicitud;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: listar las solicitudes de un cliente (solo lectura, la más reciente primero). */
public class ListarMisSolicitudesService implements ListarMisSolicitudesUseCase {

    private final SolicitudRepositoryPort repositorio;

    public ListarMisSolicitudesService(SolicitudRepositoryPort repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Solicitud> listar(ClienteId clienteId) {
        return repositorio.buscarPorCliente(clienteId);
    }
}
