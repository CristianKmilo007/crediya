package co.crediya.notificaciones.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Acceso a la tabla {@code notificaciones} con Spring Data JPA. Es una interfaz: Spring genera la implementación en
 * tiempo de ejecución (como un {@code Repository} de TypeORM o el cliente de Prisma).
 */
interface NotificacionJpaRepository extends JpaRepository<NotificacionEntity, UUID> {

    /**
     * Inserta la notificación si su {@code evento_id} no existe. {@code ON CONFLICT (evento_id) DO NOTHING} hace la
     * comprobación y la inserción en UNA sola instrucción atómica: si dos entregas del mismo evento llegan a la vez, la
     * segunda espera a que la primera confirme y entonces no inserta nada. Devuelve las filas insertadas
     * (1 = primera vez, 0 = evento repetido).
     *
     * <p>Es una consulta nativa a propósito: JPA no tiene una forma estándar de decir "ON CONFLICT DO NOTHING", y
     * {@code save()} lanzaría una excepción por la restricción UNIQUE en lugar de ignorar el duplicado (y dejaría la
     * transacción inutilizable).
     */
    @Modifying
    @Query(value = """
            INSERT INTO notificaciones (id, evento_id, cliente_id, tipo, mensaje, ocurrido_en)
            VALUES (:id, :eventoId, :clienteId, :tipo, :mensaje, :ocurridoEn)
            ON CONFLICT (evento_id) DO NOTHING
            """, nativeQuery = true)
    int insertarSiNoExiste(@Param("id") UUID id, @Param("eventoId") UUID eventoId,
                           @Param("clienteId") String clienteId, @Param("tipo") String tipo,
                           @Param("mensaje") String mensaje, @Param("ocurridoEn") Instant ocurridoEn);

    /**
     * Las notificaciones más recientes del cliente. Spring Data deriva la consulta del nombre del método:
     * {@code WHERE cliente_id = ? ORDER BY ocurrido_en DESC, id DESC LIMIT ?}. El índice
     * {@code (cliente_id, ocurrido_en DESC)} sirve el filtro y el orden; el {@code id} solo desempata, para que dos
     * hechos del mismo instante salgan siempre en el mismo orden.
     */
    List<NotificacionEntity> findByClienteIdOrderByOcurridoEnDescIdDesc(String clienteId, Limit limite);
}
