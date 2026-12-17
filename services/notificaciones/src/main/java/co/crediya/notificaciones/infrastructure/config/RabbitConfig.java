package co.crediya.notificaciones.infrastructure.config;

import java.util.Map;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ de este servicio: los dos exchanges, la cola {@code notificaciones.eventos} con sus tres
 * enlaces y su cola de mensajes fallidos (DLQ).
 *
 * <p>Un exchange de tipo "topic" enruta cada mensaje a las colas cuyo patrón coincide con la clave de enrutamiento.
 * Notificaciones solo consume (no publica) y se enlaza con comodines a TODOS los eventos de interés:
 * {@code solicitud.*}, {@code credito.*} y {@code pago.*}. Así, cuando otro servicio agregue un evento nuevo bajo uno de
 * esos prefijos, llegará aquí sin cambiar la topología (el oyente lo ignora si no lo conoce). Con el mismo mensaje
 * {@code solicitud.aprobada} cartera recibe el suyo por otra cola: es el reparto ("fan-out") que muestra la demostración.
 *
 * <p>Spring AMQP declara los beans {@code Exchange}/{@code Queue}/{@code Binding} automáticamente en el broker al abrir
 * la primera conexión. Declarar algo que ya existe con los mismos argumentos no tiene efecto, así que varios servicios
 * pueden declarar los mismos exchanges sin problema y el orden de arranque no importa.
 *
 * <h3>Dead-letter (cola de mensajes muertos)</h3>
 * Si un mensaje no se puede procesar después de los 3 intentos, el consumidor lo rechaza SIN devolverlo a la cola y
 * RabbitMQ lo reenvía al exchange indicado en {@code x-dead-letter-exchange} ({@code crediya.eventos.dlx}). Allí queda
 * guardado en {@code notificaciones.eventos.dlq} para que una persona lo revise, en lugar de bloquear la cola o
 * perderse. {@code x-dead-letter-routing-key} se fija al nombre de la DLQ, la misma convención de cartera: sin ella
 * el mensaje conservaría su clave original y las DLQ de varios servicios se mezclarían.
 */
@Configuration
public class RabbitConfig {

    /** Nombre del exchange de eventos de dominio compartido por todos los servicios. */
    public static final String EXCHANGE_EVENTOS = "crediya.eventos";
    /** Exchange al que RabbitMQ envía los mensajes rechazados sin reencolar. */
    public static final String EXCHANGE_MUERTOS = "crediya.eventos.dlx";
    /** Cola de este servicio con todos los eventos que generan notificaciones. */
    public static final String COLA_EVENTOS = "notificaciones.eventos";
    /** Cola de mensajes muertos de la anterior; también es la clave de enrutamiento en el exchange de muertos. */
    public static final String COLA_EVENTOS_DLQ = "notificaciones.eventos.dlq";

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
    Queue colaEventos() {
        return QueueBuilder.durable(COLA_EVENTOS)
                .withArguments(Map.of(
                        "x-dead-letter-exchange", EXCHANGE_MUERTOS,
                        "x-dead-letter-routing-key", COLA_EVENTOS_DLQ))
                .build();
    }

    @Bean
    Queue colaEventosDlq() {
        return QueueBuilder.durable(COLA_EVENTOS_DLQ).build();
    }

    @Bean
    Binding enlaceSolicitudes(Queue colaEventos, TopicExchange eventosExchange) {
        return BindingBuilder.bind(colaEventos).to(eventosExchange).with("solicitud.*");
    }

    @Bean
    Binding enlaceCreditos(Queue colaEventos, TopicExchange eventosExchange) {
        return BindingBuilder.bind(colaEventos).to(eventosExchange).with("credito.*");
    }

    @Bean
    Binding enlacePagos(Queue colaEventos, TopicExchange eventosExchange) {
        return BindingBuilder.bind(colaEventos).to(eventosExchange).with("pago.*");
    }

    @Bean
    Binding enlaceDlq(Queue colaEventosDlq, TopicExchange muertosExchange) {
        return BindingBuilder.bind(colaEventosDlq).to(muertosExchange).with(COLA_EVENTOS_DLQ);
    }
}
