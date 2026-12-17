package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repositorio de Spring Data: Spring genera la implementación en tiempo de ejecución a partir de
 * los nombres de los métodos (como los repositorios de TypeORM, pero sin escribir el cuerpo).
 *
 * <p>{@code @EntityGraph(attributePaths = "cuotas")} trae el crédito y sus cuotas en una sola consulta (JOIN), en
 * lugar de una consulta adicional por crédito al recorrer las cuotas (el clásico problema "N+1").
 */
interface CreditoJpaRepository extends JpaRepository<CreditoEntity, UUID> {

    @Override
    @EntityGraph(attributePaths = "cuotas")
    Optional<CreditoEntity> findById(UUID id);

    @EntityGraph(attributePaths = "cuotas")
    List<CreditoEntity> findByClienteIdOrderByDesembolsadoEnDesc(String clienteId);

    boolean existsBySolicitudId(UUID solicitudId);

    boolean existsByIdAndClienteId(UUID id, String clienteId);
}
