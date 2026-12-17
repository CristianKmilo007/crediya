package co.crediya.notificaciones;

import static org.awaitility.Awaitility.await;

import co.crediya.notificaciones.infrastructure.config.JwtProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base común de las pruebas de integración (*IT): aplicación completa en un puerto aleatorio con PostgreSQL y
 * RabbitMQ reales en contenedores.
 *
 * <p>Todas las clases *IT heredan exactamente las mismas anotaciones, así que Spring reutiliza un único contexto (y por
 * tanto un único juego de contenedores) en toda la ejecución: arrancar los contenedores cuesta decenas de segundos y no
 * conviene repetirlo en cada clase.
 *
 * <p>El secreto JWT llega por la variable de entorno JWT_SECRET que define el pom para surefire y failsafe. La espera
 * inicial del reintento del oyente baja a 100 ms para que las pruebas de mensajes fallidos no tarden segundos.
 *
 * <p>Incluye utilidades que usan varias pruebas: publicar un evento como lo haría otro servicio, esperar mensajes y
 * preparar filas.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.rabbitmq.listener.simple.retry.initial-interval=100ms")
@Import({TestcontainersConfiguration.class, GanchosDePrueba.Configuracion.class})
public abstract class IntegracionBase {

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected RabbitTemplate rabbit;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected JwtProperties jwt;
    @LocalServerPort
    protected int puerto;

    private final HttpClient http = HttpClient.newHttpClient();

    /** Respuesta HTTP ya interpretada: estado, tipo de contenido, texto crudo y JSON (nulo si no hay cuerpo). */
    protected record Respuesta(int estado, String tipoDeContenido, String texto, JsonNode json) {
    }

    @AfterEach
    void limpiarGanchos() {
        GanchosDePrueba.limpiar();
    }

    // ---- RabbitMQ ----

    /** Arma el sobre {@code {eventoId, tipo, ocurridoEn, datos}} que publican los demás servicios. */
    protected static String sobre(UUID eventoId, String tipo, String ocurridoEn, String datos) {
        return "{\"eventoId\":\"" + eventoId + "\",\"tipo\":\"" + tipo + "\",\"ocurridoEn\":\"" + ocurridoEn
                + "\",\"datos\":" + datos + "}";
    }

    /** Publica un cuerpo cualquiera en {@code crediya.eventos} con la clave de enrutamiento y el message_id indicados. */
    protected void publicar(String claveDeEnrutamiento, UUID eventoId, String cuerpo) {
        Message mensaje = MessageBuilder.withBody(cuerpo.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(eventoId.toString())
                .build();
        rabbit.send("crediya.eventos", claveDeEnrutamiento, mensaje);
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

    // ---- HTTP (servidor real en un puerto aleatorio) ----

    protected String tokenCliente(String clienteId) {
        return new TokensDePrueba(jwt.secret()).cliente(clienteId);
    }

    /**
     * Hace una petición HTTP real. La ruta viaja EXACTAMENTE como se escribe: {@code URI.create} no la normaliza (a
     * diferencia de MockMvc, que construye la petición por dentro), así que sirve para probar rutas como
     * {@code /api/notificaciones;x=1} que el cortafuegos de Spring Security rechaza.
     */
    protected Respuesta enviar(String metodo, String ruta, String token) throws Exception {
        HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta));
        if (token != null) {
            peticion.header("Authorization", "Bearer " + token);
        }
        peticion.method(metodo, HttpRequest.BodyPublishers.noBody());
        HttpResponse<String> r = http.send(peticion.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode cuerpo = r.body() == null || r.body().isBlank() ? null : json.readTree(r.body());
        return new Respuesta(r.statusCode(), r.headers().firstValue("Content-Type").orElse(""), r.body(), cuerpo);
    }

    // ---- Base de datos ----

    protected int contarPorEvento(UUID eventoId) {
        return jdbc.queryForObject("SELECT count(*) FROM notificaciones WHERE evento_id = ?", Integer.class, eventoId);
    }

    /** Espera a que el oyente guarde la notificación del evento. */
    protected void esperarFila(UUID eventoId) {
        await().atMost(Duration.ofSeconds(20)).until(() -> contarPorEvento(eventoId) == 1);
    }

    /** Identificador de cliente único por prueba (máximo 20 caracteres, el límite de la columna cliente_id). */
    protected static String clienteUnico(String prefijo) {
        return prefijo + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Inserta una notificación directamente en la tabla (para preparar datos de las pruebas de consulta). */
    protected void insertarNotificacion(String clienteId, String tipo, String mensaje, Instant ocurridoEn) {
        jdbc.update("INSERT INTO notificaciones (id, evento_id, cliente_id, tipo, mensaje, ocurrido_en) "
                + "VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), UUID.randomUUID(), clienteId, tipo, mensaje,
                java.sql.Timestamp.from(ocurridoEn));
    }
}
