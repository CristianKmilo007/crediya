package co.crediya.cartera.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Fila de {@code eventos_procesados}: un evento entrante que ya se procesó (ver el puerto que la usa). */
@Entity
@Table(name = "eventos_procesados")
class EventoProcesadoEntity {

    @Id
    @Column(name = "evento_id")
    UUID eventoId;

    @Column(name = "procesado_en", nullable = false)
    Instant procesadoEn;

    protected EventoProcesadoEntity() {
        // Constructor requerido por JPA.
    }
}
