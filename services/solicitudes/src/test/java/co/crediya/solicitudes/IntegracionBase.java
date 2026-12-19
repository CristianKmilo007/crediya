package co.crediya.solicitudes;

import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base común de las pruebas de integración (*IT): aplicación completa en un puerto aleatorio con
 * PostgreSQL, Redis y RabbitMQ reales en contenedores.
 *
 * <p>Todas las clases *IT heredan exactamente las mismas anotaciones, así que Spring reutiliza un único
 * contexto (y por tanto un único juego de contenedores) en toda la ejecución: arrancar tres contenedores
 * cuesta decenas de segundos y no conviene repetirlo en cada clase.
 *
 * <p>El límite de simulaciones se fija en 3 por minuto para poder probar el 429 con pocas peticiones.
 * El secreto JWT llega por la variable de entorno JWT_SECRET que define el pom para surefire y failsafe.
 *
 * <p>Incluye utilidades que usan varias pruebas: acceso a la base de datos y a RabbitMQ, y colas de prueba
 * (durables, porque RabbitMQ 4 no admite otras) que se borran al terminar cada prueba. Es {@code public} para que
 * las pruebas de otros paquetes (por ejemplo la del relay, que necesita acceso a clases del paquete de mensajería)
 * puedan heredarla.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "crediya.simulacion.limite-por-minuto=3")
@Import(TestcontainersConfiguration.class)
public abstract class IntegracionBase {

    @LocalServerPort
    protected int puerto;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected RabbitTemplate rabbit;
    @Autowired
    protected RabbitAdmin admin;
    @Autowired
    protected JsonMapper json;

    private final List<String> colasCreadas = new ArrayList<>();

    @AfterEach
    void limpiarColasDePrueba() {
        colasCreadas.forEach(admin::deleteQueue);
        colasCreadas.clear();
    }

    /** Crea una cola durable de prueba enlazada a {@code crediya.eventos}; se borra al terminar la prueba. */
    protected Queue colaEnlazada(String prefijo, String clave) {
        TopicExchange exchange = new TopicExchange("crediya.eventos", true, false);
        admin.declareExchange(exchange);
        Queue cola = new Queue(prefijo + "." + UUID.randomUUID(), true, false, false);
        admin.declareQueue(cola);
        admin.declareBinding(BindingBuilder.bind(cola).to(exchange).with(clave));
        colasCreadas.add(cola.getName());
        return cola;
    }

    /** Espera un mensaje de la cola cuyo texto contenga {@code fragmento} (ignora los demás). */
    protected Message esperarMensaje(String cola, String fragmento) {
        AtomicReference<Message> recibido = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(20)).until(() -> {
            Message m = rabbit.receive(cola);
            if (m != null && new String(m.getBody(), StandardCharsets.UTF_8).contains(fragmento)) {
                recibido.set(m);
                return true;
            }
            return false;
        });
        return recibido.get();
    }

    protected JsonNode leer(Message mensaje) {
        return json.readTree(new String(mensaje.getBody(), StandardCharsets.UTF_8));
    }
}
