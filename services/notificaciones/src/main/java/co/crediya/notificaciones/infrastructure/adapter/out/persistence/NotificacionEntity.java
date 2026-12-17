package co.crediya.notificaciones.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Fila de la tabla {@code notificaciones}: la forma en que JPA ve una notificación. Es un detalle de infraestructura;
 * el dominio trabaja con {@code Notificacion} y el {@link NotificacionPersistenceMapper} traduce entre ambas.
 *
 * <p>Equivale a una entidad de TypeORM ({@code @Entity()} con {@code @Column()}). Aquí solo se LEE a través de ella:
 * las filas nuevas se insertan con una sentencia SQL propia (ver {@link NotificacionJpaRepository}) que ignora los
 * duplicados. El esquema lo crea Flyway y Hibernate solo comprueba, al arrancar, que esta clase coincida con la tabla.
 *
 * <p>{@code tipo} se guarda como texto (el nombre del enum): así el valor de la base de datos es legible y no depende
 * del orden de las constantes.
 */
@Entity
@Table(name = "notificaciones")
class NotificacionEntity {

    @Id
    UUID id;

    @Column(name = "evento_id", nullable = false)
    UUID eventoId;

    @Column(name = "cliente_id", nullable = false, length = 20)
    String clienteId;

    @Column(nullable = false, length = 30)
    String tipo;

    @Column(nullable = false, length = 600)
    String mensaje;

    @Column(name = "ocurrido_en", nullable = false)
    Instant ocurridoEn;

    protected NotificacionEntity() {
        // Constructor requerido por JPA.
    }
}
