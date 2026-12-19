package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Entidad JPA: una fila de la tabla {@code tasas} (tasa efectiva anual y fecha desde la que rige). */
@Entity
@Table(name = "tasas")
public class TasaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(name = "tasa_efectiva_anual", nullable = false)
    BigDecimal tasaEfectivaAnual;

    @Column(name = "vigente_desde", nullable = false)
    Instant vigenteDesde;

    protected TasaEntity() {
        // Constructor requerido por JPA.
    }

    /** Porcentaje efectivo anual, por ejemplo 24.50. */
    public BigDecimal tasaEfectivaAnual() {
        return tasaEfectivaAnual;
    }
}
