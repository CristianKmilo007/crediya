package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import co.crediya.solicitudes.domain.EstadoSolicitud;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Entidad JPA: la fila de la tabla {@code solicitudes}.
 *
 * <p>Es un tipo distinto del agregado {@code Solicitud} del dominio, a propósito: el dominio no
 * conoce JPA, y esta clase no tiene reglas de negocio. {@link SolicitudPersistenceMapper} traduce entre
 * las dos. (En NestJS con TypeORM es la diferencia entre la {@code @Entity} y la clase de dominio.)
 *
 * <p>JPA exige un constructor sin argumentos y campos modificables, por eso esta clase es un simple
 * contenedor de datos. Los campos son visibles solo dentro del paquete (nadie fuera del adaptador debe tocarlos).
 */
@Entity
@Table(name = "solicitudes")
class SolicitudEntity {

    @Id
    UUID id;

    @Column(name = "cliente_id", nullable = false)
    String clienteId;

    @Column(nullable = false)
    BigDecimal monto;

    @Column(name = "plazo_meses", nullable = false)
    int plazoMeses;

    @Column(name = "ingresos_mensuales", nullable = false)
    BigDecimal ingresosMensuales;

    @Column(name = "tasa_efectiva_anual", nullable = false)
    BigDecimal tasaEfectivaAnual;

    @Column(name = "cuota_mensual", nullable = false)
    BigDecimal cuotaMensual;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    EstadoSolicitud estado;

    @Column(name = "motivo_rechazo")
    String motivoRechazo;

    @Column(name = "creada_en", nullable = false)
    Instant creadaEn;

    @Column(name = "resuelta_en")
    Instant resueltaEn;

    /**
     * Bloqueo optimista: JPA incrementa este número en cada UPDATE y lo incluye en el WHERE
     * ({@code UPDATE ... WHERE id=? AND version=?}). Si otra transacción modificó la fila antes,
     * no se actualiza ninguna fila y se lanza una excepción de concurrencia (HTTP 409).
     */
    @Version
    Long version;

    protected SolicitudEntity() {
        // Constructor requerido por JPA.
    }
}
