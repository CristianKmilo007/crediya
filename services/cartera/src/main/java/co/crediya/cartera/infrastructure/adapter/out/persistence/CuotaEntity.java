package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.EstadoCuota;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Entidad JPA: la fila de la tabla {@code cuotas}. Ver {@link CreditoEntity}. */
@Entity
@Table(name = "cuotas")
class CuotaEntity {

    @Id
    UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "credito_id", nullable = false)
    CreditoEntity credito;

    @Column(nullable = false)
    int numero;

    @Column(name = "fecha_vencimiento", nullable = false)
    LocalDate fechaVencimiento;

    @Column(nullable = false)
    BigDecimal valor;

    @Column(nullable = false)
    BigDecimal capital;

    @Column(nullable = false)
    BigDecimal interes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    EstadoCuota estado;

    @Column(name = "pagada_en")
    Instant pagadaEn;

    protected CuotaEntity() {
        // Constructor requerido por JPA.
    }
}
