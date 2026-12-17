package co.crediya.cartera.infrastructure.adapter.out.messaging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Fila de la bandeja de salida ({@code outbox_eventos}): un evento de dominio ya serializado
 * que está pendiente de enviar a RabbitMQ, o ya enviado ({@code publicadoEn} no nulo).
 *
 * <p>Ver la migración V3 para la explicación completa del patrón "transactional outbox".
 */
@Entity
@Table(name = "outbox_eventos")
class OutboxEventoEntity {

    /** Es el {@code eventoId} del sobre y el {@code message_id} AMQP. */
    @Id
    UUID id;

    /** Clave de enrutamiento, por ejemplo {@code pago.aplicado}. */
    @Column(nullable = false)
    String tipo;

    @Column(name = "ocurrido_en", nullable = false)
    Instant ocurridoEn;

    /** Contenido {@code datos} del sobre, como texto JSON. */
    @Column(nullable = false)
    String datos;

    /** Nulo mientras el evento está pendiente. */
    @Column(name = "publicado_en")
    Instant publicadoEn;

    /** Cuántas veces falló la publicación (sin cola de destino o rechazo del broker). */
    @Column(nullable = false)
    int intentos;

    /** No se reintenta antes de este instante (espera exponencial entre intentos). */
    @Column(name = "proximo_intento", nullable = false)
    Instant proximoIntento;

    protected OutboxEventoEntity() {
        // Constructor requerido por JPA.
    }
}
