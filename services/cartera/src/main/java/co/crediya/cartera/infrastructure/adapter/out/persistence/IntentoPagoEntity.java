package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.MetodoPagoIntento;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Entidad JPA: la fila de la tabla {@code intentos_pago}. Ver {@link CreditoEntity} para la razón de separarla del
 * tipo de dominio {@code IntentoPago}; {@link IntentoPagoPersistenceMapper} traduce entre los dos.
 *
 * <p>No lleva {@code @Version}: la concurrencia sobre un mismo intento se controla con un bloqueo pesimista de la fila
 * (ver {@link IntentoPagoJpaRepository#buscarBloqueando}) y la de intentos distintos con el índice único parcial
 * {@code uq_intentos_pago_pendiente}. El crédito se referencia solo por su identificador, sin relación JPA.
 */
@Entity
@Table(name = "intentos_pago")
class IntentoPagoEntity {

    @Id
    UUID id;

    @Column(name = "credito_id", nullable = false)
    UUID creditoId;

    @Column(name = "cliente_id", nullable = false)
    String clienteId;

    @Column(name = "numero_cuota", nullable = false)
    int numeroCuota;

    @Column(nullable = false)
    BigDecimal valor;

    @Column(nullable = false)
    String pasarela;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_pago", nullable = false)
    MetodoPagoIntento metodoPago;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    EstadoIntentoPago estado;

    @Column(name = "transaccion_id")
    String transaccionId;

    @Column(name = "url_pago")
    String urlPago;

    @Column
    String motivo;

    @Column(name = "creado_en", nullable = false)
    Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    Instant actualizadoEn;

    protected IntentoPagoEntity() {
        // Constructor requerido por JPA.
    }
}
