package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Movimiento;
import co.crediya.cartera.domain.SolicitudId;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: implementa el puerto {@link CreditoRepositoryPort} con JPA.
 * Es el único lugar donde el dominio se encuentra con la base de datos.
 */
@Component
class CreditoRepositoryAdapter implements CreditoRepositoryPort {

    private final CreditoJpaRepository creditos;
    private final MovimientoJpaRepository movimientos;
    private final CreditoPersistenceMapper mapper;

    CreditoRepositoryAdapter(CreditoJpaRepository creditos, MovimientoJpaRepository movimientos,
                             CreditoPersistenceMapper mapper) {
        this.creditos = creditos;
        this.movimientos = movimientos;
        this.mapper = mapper;
    }

    /**
     * Inserta o actualiza. Si la fila ya existe se carga y se modifica la misma entidad (no se
     * crea una nueva): así JPA conoce el número de versión que leyó y puede detectar una modificación
     * concurrente al hacer el UPDATE. {@code saveAndFlush} escribe en la base de datos en este momento, de modo
     * que el conflicto de versión se lanza aquí, dentro del caso de uso, y no al confirmar la transacción.
     */
    @Override
    public Credito guardar(Credito credito) {
        CreditoEntity entidad = creditos.findById(credito.id().valor()).orElseGet(CreditoEntity::new);
        mapper.copiarAEntidad(credito, entidad);
        CreditoEntity guardada = creditos.saveAndFlush(entidad);
        List<Movimiento> nuevos = credito.extraerMovimientosNuevos();
        movimientos.saveAll(nuevos.stream().map(m -> mapper.aEntidad(credito.id(), m)).toList());
        movimientos.flush();
        return mapper.aDominio(guardada);
    }

    @Override
    public Optional<Credito> buscarPorId(CreditoId id) {
        return creditos.findById(id.valor()).map(mapper::aDominio);
    }

    @Override
    public List<Credito> buscarPorCliente(ClienteId clienteId) {
        return creditos.findByClienteIdOrderByDesembolsadoEnDesc(clienteId.valor()).stream()
                .map(mapper::aDominio).toList();
    }

    @Override
    public boolean existePorSolicitud(SolicitudId solicitudId) {
        return creditos.existsBySolicitudId(solicitudId.valor());
    }

    @Override
    public boolean existeDeCliente(CreditoId id, ClienteId clienteId) {
        return creditos.existsByIdAndClienteId(id.valor(), clienteId.valor());
    }
}
