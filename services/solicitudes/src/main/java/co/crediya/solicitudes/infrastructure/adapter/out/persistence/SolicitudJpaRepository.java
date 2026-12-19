package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import co.crediya.solicitudes.domain.EstadoSolicitud;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repositorio de Spring Data: Spring genera la implementación en tiempo de ejecución a partir de
 * los nombres de los métodos (como los repositorios de TypeORM, pero sin escribir el cuerpo).
 */
interface SolicitudJpaRepository extends JpaRepository<SolicitudEntity, UUID> {

    List<SolicitudEntity> findByClienteIdOrderByCreadaEnDesc(String clienteId);

    List<SolicitudEntity> findByEstadoOrderByCreadaEnAsc(EstadoSolicitud estado);
}
