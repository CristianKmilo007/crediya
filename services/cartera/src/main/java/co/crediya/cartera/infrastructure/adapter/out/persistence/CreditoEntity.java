package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.EstadoCredito;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Entidad JPA: la fila de la tabla {@code creditos}, con sus cuotas.
 *
 * <p>Es un tipo distinto del agregado {@code Credito} del dominio, a propósito: el dominio no
 * conoce JPA, y esta clase no tiene reglas de negocio. {@link CreditoPersistenceMapper} traduce entre
 * las dos. (En NestJS con TypeORM es la diferencia entre la {@code @Entity} y la clase de dominio.)
 *
 * <p>JPA exige un constructor sin argumentos y campos modificables, por eso esta clase es un simple
 * contenedor de datos. Los campos son visibles solo dentro del paquete (nadie fuera del adaptador debe tocarlos).
 */
@Entity
@Table(name = "creditos")
class CreditoEntity {

    @Id
    UUID id;

    @Column(name = "solicitud_id", nullable = false, unique = true)
    UUID solicitudId;

    @Column(name = "cliente_id", nullable = false)
    String clienteId;

    @Column(nullable = false)
    BigDecimal monto;

    @Column(name = "plazo_meses", nullable = false)
    int plazoMeses;

    @Column(name = "tasa_efectiva_anual", nullable = false)
    BigDecimal tasaEfectivaAnual;

    @Column(name = "cuota_mensual", nullable = false)
    BigDecimal cuotaMensual;

    @Column(name = "saldo_pendiente", nullable = false)
    BigDecimal saldoPendiente;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    EstadoCredito estado;

    @Column(name = "desembolsado_en", nullable = false)
    Instant desembolsadoEn;

    /**
     * Bloqueo optimista: JPA incrementa este número en cada UPDATE y lo incluye en el WHERE
     * ({@code UPDATE ... WHERE id=? AND version=?}). Si otra transacción modificó la fila antes,
     * no se actualiza ninguna fila y se lanza una excepción de concurrencia (HTTP 409).
     */
    @Version
    Long version;

    /**
     * Cuotas del crédito. {@code cascade = ALL} y {@code orphanRemoval}: las cuotas se guardan y se borran junto
     * con su crédito (son parte del mismo agregado). {@code mappedBy}: la clave foránea vive en {@code cuotas}.
     */
    @OneToMany(mappedBy = "credito", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("numero")
    List<CuotaEntity> cuotas = new ArrayList<>();

    protected CreditoEntity() {
        // Constructor requerido por JPA.
    }
}
