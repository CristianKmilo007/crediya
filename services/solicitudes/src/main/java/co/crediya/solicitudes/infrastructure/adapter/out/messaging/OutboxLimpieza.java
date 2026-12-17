package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Limpieza periódica de la bandeja de salida: borra los eventos que ya se publicaron hace más de 7 días
 * (configurable con {@code crediya.outbox.retencion}). Sin ella la tabla crecería sin límite; se conserva una semana
 * para poder investigar qué se publicó y cuándo.
 *
 * <p>Los eventos pendientes nunca se borran, sin importar su antigüedad.
 */
@Component
@ConditionalOnProperty(prefix = "crediya.outbox", name = "habilitado", havingValue = "true", matchIfMissing = true)
class OutboxLimpieza {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxLimpieza.class);

    private final OutboxEventoJpaRepository repositorio;
    private final TransactionTemplate transaccion;
    private final OutboxProperties propiedades;
    private final Clock reloj;

    OutboxLimpieza(OutboxEventoJpaRepository repositorio, TransactionTemplate transaccion,
                   OutboxProperties propiedades, Clock reloj) {
        this.repositorio = repositorio;
        this.transaccion = transaccion;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /** Borra los eventos publicados hace más tiempo que la retención. Un fallo se registra y se reintenta luego. */
    @Scheduled(fixedDelayString = "${crediya.outbox.intervalo-limpieza-ms:3600000}", initialDelayString = "60000")
    void purgarPublicados() {
        try {
            Integer borrados = transaccion.execute(estado ->
                    repositorio.borrarPublicadosAntesDe(reloj.instant().minus(propiedades.retencion())));
            if (borrados != null && borrados > 0) {
                LOG.info("Bandeja de salida: se borraron {} evento(s) publicados hace más de {}", borrados,
                        propiedades.retencion());
            }
        } catch (RuntimeException e) {
            LOG.warn("No se pudo limpiar la bandeja de salida: {}", e.toString());
        }
    }
}
