package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: implementa el puerto {@link SolicitudRepositoryPort} con JPA.
 * Es el único lugar donde el dominio se encuentra con la base de datos.
 */
@Component
class SolicitudRepositoryAdapter implements SolicitudRepositoryPort {

    private final SolicitudJpaRepository repositorio;
    private final SolicitudPersistenceMapper mapper;

    SolicitudRepositoryAdapter(SolicitudJpaRepository repositorio, SolicitudPersistenceMapper mapper) {
        this.repositorio = repositorio;
        this.mapper = mapper;
    }

    /**
     * Inserta o actualiza. Si la fila ya existe se carga y se modifica la misma entidad (no se
     * crea una nueva): así JPA conoce el número de versión que leyó y puede detectar una modificación
     * concurrente al hacer el UPDATE.
     */
    @Override
    public Solicitud guardar(Solicitud solicitud) {
        SolicitudEntity entidad = repositorio.findById(solicitud.id().valor()).orElseGet(SolicitudEntity::new);
        mapper.copiarAEntidad(solicitud, entidad);
        return mapper.aDominio(repositorio.saveAndFlush(entidad));
    }

    @Override
    public Optional<Solicitud> buscarPorId(SolicitudId id) {
        return repositorio.findById(id.valor()).map(mapper::aDominio);
    }

    @Override
    public List<Solicitud> buscarPorCliente(ClienteId clienteId) {
        return repositorio.findByClienteIdOrderByCreadaEnDesc(clienteId.valor()).stream()
                .map(mapper::aDominio).toList();
    }

    @Override
    public List<Solicitud> buscarPorEstado(EstadoSolicitud estado) {
        return repositorio.findByEstadoOrderByCreadaEnAsc(estado).stream().map(mapper::aDominio).toList();
    }
}
