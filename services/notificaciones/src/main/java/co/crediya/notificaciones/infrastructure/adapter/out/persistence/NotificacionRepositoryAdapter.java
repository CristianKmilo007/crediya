package co.crediya.notificaciones.infrastructure.adapter.out.persistence;

import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adaptador de salida de persistencia: implementa el puerto {@link NotificacionRepositoryPort} con PostgreSQL.
 *
 * <p>Es el equivalente a un proveedor de NestJS que implementa una interfaz de repositorio usando TypeORM.
 */
@Component
class NotificacionRepositoryAdapter implements NotificacionRepositoryPort {

    private final NotificacionJpaRepository repositorio;

    NotificacionRepositoryAdapter(NotificacionJpaRepository repositorio) {
        this.repositorio = repositorio;
    }

    /**
     * Inserta la notificación en su PROPIA transacción, que se confirma (commit) cuando este método vuelve.
     *
     * <p>{@code REQUIRES_NEW} hace explícita esa garantía: aunque algún día un llamador abriera una transacción, esta
     * escritura se confirmaría igual antes de volver. El caso de uso depende de eso, porque envía el SMS justo después
     * y un SMS no se puede deshacer. La transacción contiene una sola instrucción, que es atómica, y por eso el caso de
     * uso no necesita el patrón de dos clases de cartera.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean guardarSiNueva(Notificacion n) {
        int insertadas = repositorio.insertarSiNoExiste(n.id(), n.eventoId(), n.clienteId().valor(), n.tipo().name(),
                n.mensaje(), n.ocurridoEn());
        return insertadas == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Notificacion> masRecientesDe(ClienteId clienteId, int limite) {
        return repositorio.findByClienteIdOrderByOcurridoEnDescIdDesc(clienteId.valor(), Limit.of(limite)).stream()
                .map(NotificacionPersistenceMapper::aDominio)
                .toList();
    }
}
