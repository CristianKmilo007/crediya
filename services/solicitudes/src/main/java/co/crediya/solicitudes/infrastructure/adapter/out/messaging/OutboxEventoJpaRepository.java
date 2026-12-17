package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la bandeja de salida. */
interface OutboxEventoJpaRepository extends JpaRepository<OutboxEventoEntity, UUID> {

    /**
     * Toma y bloquea hasta {@code lote} eventos pendientes, del más antiguo al más reciente.
     *
     * <p>{@code FOR UPDATE SKIP LOCKED} bloquea las filas devueltas hasta que termine la transacción
     * y salta las que otra transacción ya tiene bloqueadas. Así, si hay varias réplicas del servicio
     * ejecutando el relay a la vez, cada una toma filas distintas y no se envía el mismo evento dos veces
     * en paralelo. Es una cola de trabajo sobre PostgreSQL, sin infraestructura extra.
     */
    @Query(value = """
            SELECT * FROM outbox_eventos
            WHERE publicado_en IS NULL
            ORDER BY ocurrido_en, id
            LIMIT :lote
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventoEntity> bloquearPendientes(@Param("lote") int lote);
}
