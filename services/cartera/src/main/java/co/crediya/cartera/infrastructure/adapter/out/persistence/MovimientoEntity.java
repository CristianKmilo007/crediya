package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.TipoMovimiento;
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
 * Entidad JPA: la fila de la tabla {@code movimientos}. Guarda el identificador del crédito como columna simple
 * (sin relación JPA): los movimientos se consultan siempre por crédito y paginados, nunca cargándolos junto con él.
 */
@Entity
@Table(name = "movimientos")
class MovimientoEntity {

    @Id
    UUID id;

    @Column(name = "credito_id", nullable = false)
    UUID creditoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    TipoMovimiento tipo;

    @Column(nullable = false)
    BigDecimal valor;

    @Column(name = "saldo_despues", nullable = false)
    BigDecimal saldoDespues;

    @Column(name = "ocurrido_en", nullable = false)
    Instant ocurridoEn;

    @Column(name = "numero_cuota")
    Integer numeroCuota;

    protected MovimientoEntity() {
        // Constructor requerido por JPA.
    }
}
