package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a {@code eventos_procesados}. */
interface EventoProcesadoJpaRepository extends JpaRepository<EventoProcesadoEntity, UUID> {

    /**
     * Inserta el evento si no existe. {@code ON CONFLICT DO NOTHING} hace la comprobación y la inserción en una
     * sola instrucción atómica: si dos entregas del mismo evento llegan a la vez, la segunda espera a que la primera
     * confirme y entonces no inserta nada. Devuelve el número de filas insertadas (1 = primera vez, 0 = repetido).
     */
    @Modifying
    @Query(value = """
            INSERT INTO eventos_procesados (evento_id, procesado_en) VALUES (:eventoId, :procesadoEn)
            ON CONFLICT (evento_id) DO NOTHING
            """, nativeQuery = true)
    int insertarSiNoExiste(@Param("eventoId") UUID eventoId, @Param("procesadoEn") Instant procesadoEn);

    /** Borra los registros procesados antes de {@code limite}; devuelve cuántos. */
    @Modifying
    @Query("DELETE FROM EventoProcesadoEntity e WHERE e.procesadoEn < :limite")
    int borrarProcesadosAntesDe(@Param("limite") Instant limite);
}
