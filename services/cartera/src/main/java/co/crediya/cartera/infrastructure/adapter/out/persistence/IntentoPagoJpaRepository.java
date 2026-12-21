package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.EstadoIntentoPago;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repositorio de Spring Data de {@link IntentoPagoEntity}. Ver {@link CreditoJpaRepository}. */
interface IntentoPagoJpaRepository extends JpaRepository<IntentoPagoEntity, UUID> {

    /**
     * Carga el intento bloqueando su fila ({@code SELECT ... FOR UPDATE}) hasta que termine la transacción. Exige una
     * transacción abierta; el llamador la aporta.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from IntentoPagoEntity i where i.id = :id")
    Optional<IntentoPagoEntity> buscarBloqueando(@Param("id") UUID id);

    Optional<IntentoPagoEntity> findByCreditoIdAndNumeroCuotaAndEstado(UUID creditoId, int numeroCuota,
                                                                       EstadoIntentoPago estado);

    /**
     * Pendientes con cobro creados en {@code [desde, hasta)}, del más antiguo al más reciente. El límite se pasa con
     * {@link Pageable} porque JPQL no admite {@code LIMIT} parametrizado.
     */
    @Query("""
            select i from IntentoPagoEntity i
            where i.estado = co.crediya.cartera.domain.EstadoIntentoPago.PENDIENTE
              and i.transaccionId is not null
              and i.creadoEn >= :desde and i.creadoEn < :hasta
            order by i.creadoEn asc
            """)
    List<IntentoPagoEntity> buscarPendientesConCobro(@Param("desde") Instant desde, @Param("hasta") Instant hasta,
                                                     Pageable limite);
}
