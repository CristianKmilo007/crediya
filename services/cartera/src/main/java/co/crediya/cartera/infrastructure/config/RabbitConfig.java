package co.crediya.cartera.infrastructure.config;

import java.util.Map;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Topología de RabbitMQ de este servicio: los dos exchanges, la cola de {@code solicitud.aprobada} y su cola de
 * mensajes fallidos (DLQ).
 *
 * <p>Un exchange de tipo "topic" enruta cada mensaje a las colas cuyo patrón coincide con la clave
 * de enrutamiento (por ejemplo, {@code solicitud.*}). Cartera publica en {@code crediya.eventos} y consume una cola
 * propia enlazada a ese mismo exchange.
 *
 * <p>Spring AMQP declara los beans {@code Exchange}/{@code Queue}/{@code Binding} automáticamente en el broker al abrir
 * la primera conexión. Declarar algo que ya existe con los mismos argumentos no tiene efecto, así que
 * varios servicios pueden declarar los mismos exchanges sin problema y el orden de arranque no importa.
 *
 * <h3>Dead-letter (cola de mensajes muertos)</h3>
 * Si un mensaje no se puede procesar después de los reintentos, el consumidor lo rechaza SIN devolverlo a la cola
 * y RabbitMQ lo reenvía al exchange indicado en {@code x-dead-letter-exchange} ({@code crediya.eventos.dlx}).
 * Allí queda guardado en {@code cartera.solicitud-aprobada.dlq} para que una persona lo revise, en lugar de
 * bloquear la cola o perderse.
 *
 * <p><b>Clave de enrutamiento de los muertos:</b> {@code x-dead-letter-routing-key} se fija al NOMBRE de la DLQ
 * ({@code cartera.solicitud-aprobada.dlq}). Si no se fijara, el mensaje conservaría su clave original
 * ({@code solicitud.aprobada}) y las DLQ de varios servicios enlazadas con patrones amplios mezclarían sus
 * mensajes. Con el nombre de la DLQ como clave, cada una recibe solo lo suyo. (Convención para los demás servicios:
 * su DLQ es {@code <cola>.dlq} y su clave de muerto es ese mismo nombre.)
 */
@Configuration
@EnableScheduling
public class RabbitConfig {

    /** Nombre del exchange de eventos de dominio compartido por todos los servicios. */
    public static final String EXCHANGE_EVENTOS = "crediya.eventos";
    /** Exchange al que RabbitMQ envía los mensajes rechazados sin reencolar. */
    public static final String EXCHANGE_MUERTOS = "crediya.eventos.dlx";
    /** Cola de este servicio para los eventos de solicitudes aprobadas. */
    public static final String COLA_SOLICITUD_APROBADA = "cartera.solicitud-aprobada";
    /** Cola de mensajes muertos de la anterior; también es la clave de enrutamiento en el exchange de muertos. */
    public static final String COLA_SOLICITUD_APROBADA_DLQ = "cartera.solicitud-aprobada.dlq";
    /** Clave de enrutamiento del evento que cartera consume. */
    public static final String CLAVE_SOLICITUD_APROBADA = "solicitud.aprobada";

    @Bean
    TopicExchange eventosExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE_EVENTOS).durable(true).build();
    }

    @Bean
    TopicExchange muertosExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE_MUERTOS).durable(true).build();
    }

    /** Cola durable (RabbitMQ 4 rechaza las colas que no son durables ni exclusivas) con destino de mensajes muertos. */
    @Bean
    Queue colaSolicitudAprobada() {
        return QueueBuilder.durable(COLA_SOLICITUD_APROBADA)
                .withArguments(Map.of(
                        "x-dead-letter-exchange", EXCHANGE_MUERTOS,
                        "x-dead-letter-routing-key", COLA_SOLICITUD_APROBADA_DLQ))
                .build();
    }

    @Bean
    Queue colaSolicitudAprobadaDlq() {
        return QueueBuilder.durable(COLA_SOLICITUD_APROBADA_DLQ).build();
    }

    @Bean
    Binding enlaceSolicitudAprobada(Queue colaSolicitudAprobada, TopicExchange eventosExchange) {
        return BindingBuilder.bind(colaSolicitudAprobada).to(eventosExchange).with(CLAVE_SOLICITUD_APROBADA);
    }

    @Bean
    Binding enlaceSolicitudAprobadaDlq(Queue colaSolicitudAprobadaDlq, TopicExchange muertosExchange) {
        return BindingBuilder.bind(colaSolicitudAprobadaDlq).to(muertosExchange).with(COLA_SOLICITUD_APROBADA_DLQ);
    }
}
