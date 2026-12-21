package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import co.crediya.cartera.infrastructure.config.JwtProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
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
 * <p>El secreto JWT llega por la variable de entorno JWT_SECRET que define el pom para surefire y failsafe. La espera
 * inicial del reintento del oyente baja a 100 ms para que las pruebas de mensajes fallidos no tarden segundos.
 *
 * <p>Incluye utilidades que usan varias pruebas: publicar un evento {@code solicitud.aprobada} como lo haría el
 * servicio de solicitudes, crear colas de prueba (durables, porque RabbitMQ 4 no admite otras) y hacer peticiones HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.rabbitmq.listener.simple.retry.initial-interval=100ms")
@Import({TestcontainersConfiguration.class, GanchosDePrueba.Configuracion.class})
public abstract class IntegracionBase {

    /** Respuesta HTTP ya interpretada: estado, texto crudo y JSON. */
    protected record Respuesta(int estado, String texto, JsonNode json) {
    }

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
    @Autowired
    protected JwtProperties jwt;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<String> colasCreadas = new ArrayList<>();

    @AfterEach
    void limpiarColasDePrueba() {
        colasCreadas.forEach(admin::deleteQueue);
        colasCreadas.clear();
        GanchosDePrueba.limpiar();
    }

    // ---- RabbitMQ ----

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

    /** Arma el sobre de un evento {@code solicitud.aprobada} igual al que publica el servicio de solicitudes. */
    protected static String sobreAprobada(UUID eventoId, UUID solicitudId, String clienteId, String monto, int plazo,
                                          String cuota) {
        return "{\"eventoId\":\"" + eventoId + "\",\"tipo\":\"solicitud.aprobada\",\"ocurridoEn\":\"2026-12-17T10:00:00Z\","
                + "\"datos\":{\"solicitudId\":\"" + solicitudId + "\",\"clienteId\":\"" + clienteId + "\",\"monto\":" + monto
                + ",\"plazoMeses\":" + plazo + ",\"tasaEfectivaAnual\":24.50,\"cuotaMensual\":" + cuota + "}}";
    }

    /** Publica un cuerpo cualquiera en {@code crediya.eventos} con la clave {@code solicitud.aprobada}. */
    protected void publicarAprobada(UUID eventoId, String cuerpo) {
        Message mensaje = MessageBuilder.withBody(cuerpo.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(eventoId.toString())
                .build();
        rabbit.send("crediya.eventos", "solicitud.aprobada", mensaje);
    }

    /**
     * Crea un crédito por el camino real (evento {@code solicitud.aprobada} -> oyente -> caso de uso) y devuelve su
     * identificador. Monto 10.000.000 a 12 meses, cuota 936.496,68.
     */
    protected UUID crearCredito(String clienteId) {
        UUID solicitudId = UUID.randomUUID();
        publicarAprobada(UUID.randomUUID(), sobreAprobada(UUID.randomUUID(), solicitudId, clienteId, "10000000.00", 12,
                "936496.68"));
        AtomicReference<UUID> creditoId = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(20)).until(() -> {
            List<UUID> filas = jdbc.queryForList("SELECT id FROM creditos WHERE solicitud_id = ?", UUID.class, solicitudId);
            if (filas.isEmpty()) {
                return false;
            }
            creditoId.set(filas.get(0));
            return true;
        });
        return creditoId.get();
    }

    /** Identificador de cliente único por prueba (máximo 20 caracteres, el límite de la columna cliente_id). */
    protected static String clienteUnico(String prefijo) {
        return prefijo + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    // ---- HTTP ----

    protected String tokenCliente(String clienteId) {
        return new TokensDePrueba(jwt.secret()).cliente(clienteId);
    }

    protected Respuesta enviar(String metodo, String ruta, String token, String llaveIdempotencia) throws Exception {
        HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta));
        if (token != null) {
            peticion.header("Authorization", "Bearer " + token);
        }
        if (llaveIdempotencia != null) {
            peticion.header("Idempotency-Key", llaveIdempotencia);
        }
        peticion.method(metodo, HttpRequest.BodyPublishers.noBody());
        HttpResponse<String> r = http.send(peticion.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode cuerpo = r.body() == null || r.body().isBlank() ? null : json.readTree(r.body());
        return new Respuesta(r.statusCode(), r.body(), cuerpo);
    }

    /** Igual que {@link #enviar}, pero con un cuerpo JSON (por ejemplo, para guardar una tarjeta). */
    protected Respuesta enviarJson(String metodo, String ruta, String token, String cuerpoJson) throws Exception {
        HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                .header("Content-Type", "application/json");
        if (token != null) {
            peticion.header("Authorization", "Bearer " + token);
        }
        peticion.method(metodo, HttpRequest.BodyPublishers.ofString(cuerpoJson, StandardCharsets.UTF_8));
        HttpResponse<String> r = http.send(peticion.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode cuerpo = r.body() == null || r.body().isBlank() ? null : json.readTree(r.body());
        return new Respuesta(r.statusCode(), r.body(), cuerpo);
    }

    protected Respuesta pagar(UUID creditoId, int cuota, String token, String llave) throws Exception {
        return enviar("POST", "/api/creditos/" + creditoId + "/cuotas/" + cuota + "/pago", token, llave);
    }

    protected void assertCodigo(Respuesta respuesta, int estado, String codigo) {
        assertThat(respuesta.estado()).as(respuesta.texto()).isEqualTo(estado);
        assertThat(respuesta.json().get("codigo").asString()).isEqualTo(codigo);
    }
}
