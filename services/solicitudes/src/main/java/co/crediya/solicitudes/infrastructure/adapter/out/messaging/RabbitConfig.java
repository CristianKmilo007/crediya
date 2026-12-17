package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Topología de RabbitMQ que le corresponde a este servicio: solo el exchange de eventos.
 *
 * <p>Un exchange de tipo "topic" enruta cada mensaje a las colas cuyo patrón coincide con la clave
 * de enrutamiento (por ejemplo, {@code solicitud.*}). Este servicio publica pero no consume, así que
 * no declara colas: cada consumidor (cartera, notificaciones) declara la suya y la enlaza aquí.
 *
 * <p>Spring AMQP declara los beans {@code Exchange}/{@code Queue} automáticamente en el broker al abrir
 * la primera conexión. Declarar algo que ya existe con los mismos argumentos no tiene efecto, así que
 * varios servicios pueden declarar el mismo exchange sin problema.
 */
@Configuration
@EnableScheduling
class RabbitConfig {

    /** Nombre del exchange de eventos de dominio compartido por todos los servicios. */
    static final String EXCHANGE_EVENTOS = "crediya.eventos";

    @Bean
    TopicExchange eventosExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE_EVENTOS).durable(true).build();
    }
}
