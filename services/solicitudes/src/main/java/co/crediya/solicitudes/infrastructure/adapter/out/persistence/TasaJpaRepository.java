package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repositorio de Spring Data para la tabla de tasas. Es público porque lo usa el adaptador de caché. */
public interface TasaJpaRepository extends JpaRepository<TasaEntity, Long> {

    /** La tasa vigente: la más reciente cuya fecha de inicio ya pasó. */
    Optional<TasaEntity> findFirstByVigenteDesdeLessThanEqualOrderByVigenteDesdeDesc(Instant ahora);
}
