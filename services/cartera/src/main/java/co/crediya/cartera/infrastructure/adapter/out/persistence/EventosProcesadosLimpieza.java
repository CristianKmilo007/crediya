package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Limpieza periódica de {@code eventos_procesados}: borra los registros con más de 30 días de antigüedad
 * (configurable con {@code crediya.eventos-procesados.retencion}). Sin ella la tabla crecería sin límite, una fila por
 * cada evento que alguna vez llegó. Es el mismo criterio que la limpieza de la bandeja de salida.
 *
 * <p><b>El compromiso (tradeoff):</b> este registro sirve para ignorar un evento repetido. Una vez borrada la fila, si
 * RabbitMQ volviera a entregar ese mismo {@code eventoId} (algo que en la práctica no ocurre después de 30 días: las
 * repeticiones llegan en segundos o minutos), ya no se reconocería como repetido por esta tabla. Aun así NO se crearía
 * un segundo crédito, porque la segunda capa de idempotencia sigue en pie: la restricción UNIQUE de
 * {@code creditos.solicitud_id} y la comprobación {@code existePorSolicitud} del caso de uso bloquean una aprobación
 * tardía de la misma solicitud. Lo único que se pierde es el atajo barato; la garantía de fondo se conserva.
 */
@Component
class EventosProcesadosLimpieza {

    private static final Logger LOG = LoggerFactory.getLogger(EventosProcesadosLimpieza.class);

    private final EventoProcesadoJpaRepository repositorio;
    private final TransactionTemplate transaccion;
    private final EventosProcesadosProperties propiedades;
    private final Clock reloj;

    EventosProcesadosLimpieza(EventoProcesadoJpaRepository repositorio, TransactionTemplate transaccion,
                              EventosProcesadosProperties propiedades, Clock reloj) {
        this.repositorio = repositorio;
        this.transaccion = transaccion;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /** Borra los eventos procesados antes del límite de retención; un fallo se registra y se reintenta en el próximo ciclo. */
    @Scheduled(fixedDelayString = "${crediya.eventos-procesados.intervalo-limpieza-ms:3600000}",
            initialDelayString = "120000")
    void purgarAntiguos() {
        try {
            Integer borrados = transaccion.execute(estado ->
                    repositorio.borrarProcesadosAntesDe(reloj.instant().minus(propiedades.retencion())));
            if (borrados != null && borrados > 0) {
                LOG.info("Eventos procesados: se borraron {} registro(s) con más de {}", borrados,
                        propiedades.retencion());
            }
        } catch (RuntimeException e) {
            LOG.warn("No se pudo limpiar eventos_procesados: {}", e.toString());
        }
    }
}
