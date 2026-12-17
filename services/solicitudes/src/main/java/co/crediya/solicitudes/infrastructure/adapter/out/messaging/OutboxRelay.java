package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Relay de la bandeja de salida: cada segundo lee los eventos pendientes de {@code outbox_eventos},
 * los publica en el exchange {@code crediya.eventos} y los marca como publicados.
 *
 * <h3>Garantía: entrega "al menos una vez" (at-least-once)</h3>
 * Si el proceso cae después de que RabbitMQ confirmó el mensaje pero antes de confirmar la
 * transacción de base de datos, el evento sigue "pendiente" y se publicará de nuevo. Es imposible evitar
 * ese duplicado sin una transacción distribuida, así que la solución es de diseño: los consumidores son
 * <b>idempotentes</b> (guardan el {@code eventoId} que ya procesaron y ignoran repeticiones). El
 * {@code eventoId} viaja como {@code message_id} AMQP y dentro del sobre justamente para eso.
 *
 * <h3>Mensajes no enrutables y espera exponencial</h3>
 * Se publica con {@code mandatory}: si ninguna cola está enlazada al exchange (por ejemplo, porque los
 * consumidores aún no han declarado sus colas), RabbitMQ devuelve el mensaje. Ese caso se trata como "no
 * publicado": la fila queda pendiente, pero con una espera creciente ({@code min(2^intentos, 60)} segundos)
 * antes del siguiente intento. Sin esa espera, un puñado de eventos sin destino ocuparía todo el lote en cada ciclo
 * y los eventos más nuevos no se publicarían nunca ("inanición"). El rechazo explícito del broker (nack) y la falta
 * de confirmación a tiempo reciben el mismo trato. El aviso en el registro sale en el primer fallo y luego cada 10
 * intentos, no una vez por segundo.
 *
 * <p>Un evento fallido no bloquea a los demás del lote. Un error de comunicación con el broker (caído, sin
 * confirmación a tiempo) sí detiene el ciclo en curso, y el siguiente ciclo lo reintenta. Si el broker está caído, la
 * fila no se reprograma (el culpable es el broker, no el evento) y el aviso se registra en el primer fallo y luego a
 * lo sumo una vez por minuto, no cada segundo.
 *
 * <p>Es el equivalente a un {@code @Cron}/{@code @Interval} de NestJS ({@code @nestjs/schedule}).
 * {@code fixedDelay} espera a que termine un ciclo antes de contar el siguiente, así que dos ciclos
 * de la misma instancia nunca se solapan.
 */
@Component
@ConditionalOnProperty(prefix = "crediya.outbox", name = "habilitado", havingValue = "true", matchIfMissing = true)
class OutboxRelay {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long ESPERA_MAXIMA_SEGUNDOS = 60;
    /** Cada cuánto, como máximo, se repite el aviso de "broker no disponible". */
    private static final Duration INTERVALO_AVISO_BROKER = Duration.ofMinutes(1);

    private final OutboxEventoJpaRepository repositorio;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate transaccion;
    private final OutboxProperties propiedades;
    private final Clock reloj;
    /** Cuándo se registró el último aviso de broker caído; nulo si el broker respondió desde entonces. */
    private Instant ultimoAvisoBrokerCaido;

    OutboxRelay(OutboxEventoJpaRepository repositorio, RabbitTemplate rabbit, TransactionTemplate transaccion,
                OutboxProperties propiedades, Clock reloj) {
        this.repositorio = repositorio;
        this.rabbit = rabbit;
        this.transaccion = transaccion;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /** Un ciclo del relay: publica el siguiente lote de eventos pendientes. Lo invoca el planificador de Spring. */
    @Scheduled(fixedDelayString = "${crediya.outbox.intervalo-ms:1000}")
    void reenviarPendientes() {
        try {
            // Una transacción por ciclo: las filas bloqueadas con SKIP LOCKED y su marca de
            // "publicado" se confirman juntas al final.
            transaccion.executeWithoutResult(estado -> procesarLote());
        } catch (RuntimeException e) {
            // Base de datos o RabbitMQ no disponibles: no es grave, el siguiente ciclo reintenta.
            LOG.warn("No se pudo ejecutar el ciclo de la bandeja de salida: {}", e.toString());
        }
    }

    private void procesarLote() {
        List<OutboxEventoEntity> pendientes = repositorio.bloquearPendientes(propiedades.lote());
        for (OutboxEventoEntity fila : pendientes) {
            switch (publicar(fila)) {
                case PUBLICADO -> fila.publicadoEn = reloj.instant();
                // Sin cola de destino o rechazado: esta fila espera más, pero las demás pueden seguir.
                case FALLIDO -> registrarFallo(fila);
                // Sin confirmación a tiempo: la fila también espera más y el resto del lote se deja para el
                // siguiente ciclo, porque lo más probable es que el broker esté lento o caído.
                case SIN_CONFIRMACION -> {
                    registrarFallo(fila);
                    return;
                }
                // El broker no responde: no tiene sentido insistir con el resto del lote.
                case ERROR -> {
                    return;
                }
            }
        }
    }

    /** Suma un intento fallido y fija cuándo se vuelve a intentar: 2, 4, 8... hasta 60 segundos. */
    private void registrarFallo(OutboxEventoEntity fila) {
        fila.intentos++;
        long espera = Math.min(1L << Math.min(fila.intentos, 6), ESPERA_MAXIMA_SEGUNDOS);
        fila.proximoIntento = reloj.instant().plusSeconds(espera);
        if (fila.intentos == 1 || fila.intentos % 10 == 0) {
            LOG.warn("Evento {} ({}) sin publicar tras {} intento(s): ninguna cola lo recibió, el broker lo rechazó "
                    + "o no confirmó a tiempo. Próximo intento en {} s.", fila.id, fila.tipo, fila.intentos, espera);
        }
    }

    private enum Resultado { PUBLICADO, FALLIDO, SIN_CONFIRMACION, ERROR }

    /** Publica una fila y espera la confirmación del broker. */
    private Resultado publicar(OutboxEventoEntity fila) {
        String eventoId = fila.id.toString();
        Message mensaje = MessageBuilder.withBody(sobre(fila).getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setMessageId(eventoId)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        CorrelationData correlacion = new CorrelationData(eventoId);
        try {
            rabbit.send(RabbitConfig.EXCHANGE_EVENTOS, fila.tipo, mensaje, correlacion);
            CorrelationData.Confirm confirmacion = correlacion.getFuture()
                    .get(propiedades.esperaConfirmacion().toMillis(), TimeUnit.MILLISECONDS);
            brokerRespondio();
            if (correlacion.getReturned() != null || !confirmacion.ack()) {
                return Resultado.FALLIDO;
            }
            return Resultado.PUBLICADO;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Resultado.ERROR;
        } catch (TimeoutException e) {
            return Resultado.SIN_CONFIRMACION;
        } catch (ExecutionException | RuntimeException e) {
            avisarBrokerNoDisponible(eventoId, fila.tipo, e);
            return Resultado.ERROR;
        }
    }

    /**
     * Registra que el broker no está disponible, pero no más de una vez por minuto mientras siga caído.
     *
     * <p>Este fallo no reprograma la fila (la culpa es del broker, no del evento), así que el siguiente ciclo, un
     * segundo después, falla igual. Sin este control el registro se llenaría de 60 advertencias por minuto idénticas
     * y taparía los demás mensajes. Se avisa en el primer fallo y luego a lo sumo cada
     * {@link #INTERVALO_AVISO_BROKER}, hasta que el broker vuelva a responder ({@link #brokerRespondio()}); si cae
     * otra vez, se avisa de nuevo de inmediato. Solo lo usa el hilo del planificador, un ciclo a la vez, así que el
     * campo no necesita sincronización.
     */
    private void avisarBrokerNoDisponible(String eventoId, String tipo, Exception e) {
        Instant ahora = reloj.instant();
        if (ultimoAvisoBrokerCaido != null
                && Duration.between(ultimoAvisoBrokerCaido, ahora).compareTo(INTERVALO_AVISO_BROKER) < 0) {
            return;
        }
        ultimoAvisoBrokerCaido = ahora;
        LOG.warn("No se pudo publicar el evento {} ({}): {}. Mientras el broker siga caído este aviso se repite como "
                + "máximo una vez por minuto.", eventoId, tipo, e.toString());
    }

    /** El broker contestó (confirmó, rechazó o devolvió el mensaje): el siguiente fallo de conexión se avisa de nuevo. */
    private void brokerRespondio() {
        ultimoAvisoBrokerCaido = null;
    }

    /**
     * Arma el sobre {@code {eventoId, tipo, ocurridoEn, datos}}. {@code datos} ya es JSON, así que se
     * inserta tal cual: volver a leerlo y escribirlo podría alterar los decimales (1500000.00 pasaría a
     * 1500000.0). Los demás campos son UUID, un tipo fijo y una fecha ISO: no necesitan escape.
     */
    private static String sobre(OutboxEventoEntity fila) {
        return "{\"eventoId\":\"" + fila.id + "\",\"tipo\":\"" + fila.tipo
                + "\",\"ocurridoEn\":\"" + fila.ocurridoEn + "\",\"datos\":" + fila.datos + "}";
    }
}
