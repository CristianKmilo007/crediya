package co.crediya.solicitudes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flujo completo por HTTP real contra la aplicación y los contenedores:
 * login, simulación, radicación, aprobación y evento llegando a RabbitMQ; roles; límite de peticiones y caché.
 */
class FlujoHttpIT extends IntegracionBase {

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int puerto;
    @Autowired
    JsonMapper json;
    @Autowired
    RabbitAdmin admin;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    StringRedisTemplate redis;

    private String colaCreada;

    @AfterEach
    void limpiar() {
        if (colaCreada != null) {
            admin.deleteQueue(colaCreada);
            colaCreada = null;
        }
    }

    // ---- utilidades HTTP ----

    private HttpResponse<String> enviar(String metodo, String ruta, String token, String cuerpo) throws Exception {
        HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                .header("Content-Type", "application/json");
        if (token != null) {
            peticion.header("Authorization", "Bearer " + token);
        }
        peticion.method(metodo, cuerpo == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(cuerpo));
        return http.send(peticion.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String login(String usuario, String clave) throws Exception {
        HttpResponse<String> respuesta = enviar("POST", "/api/auth/login", null,
                "{\"usuario\":\"" + usuario + "\",\"clave\":\"" + clave + "\"}");
        assertThat(respuesta.statusCode()).isEqualTo(200);
        return json.readTree(respuesta.body()).get("token").asString();
    }

    private Queue colaEnlazada(String nombre, String patron) {
        TopicExchange exchange = new TopicExchange("crediya.eventos", true, false);
        admin.declareExchange(exchange);
        // RabbitMQ 4 no admite colas no durables y no exclusivas: se crea durable y se borra al terminar.
        Queue cola = new Queue(nombre, true, false, false);
        admin.declareQueue(cola);
        admin.declareBinding(BindingBuilder.bind(cola).to(exchange).with(patron));
        colaCreada = nombre;
        return cola;
    }

    // ---- pruebas ----

    @Test
    void loginRadicarAprobarYElEventoLlegaARabbitMq() throws Exception {
        Queue cola = colaEnlazada("it.flujo.aprobada", "solicitud.aprobada");
        String cliente = login("cliente1", "cliente123");
        String analista = login("analista1", "analista123");

        // El cliente radica una solicitud que el analista puede aprobar (cuota 936.496,68 <= 30 % de 4.000.000).
        HttpResponse<String> radicada = enviar("POST", "/api/solicitudes", cliente,
                "{\"monto\":10000000,\"plazoMeses\":12,\"ingresosMensuales\":4000000}");
        assertThat(radicada.statusCode()).isEqualTo(201);
        JsonNode solicitud = json.readTree(radicada.body());
        String id = solicitud.get("id").asString();
        assertThat(solicitud.get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(solicitud.get("clienteId").asString()).isEqualTo("CLI-001");
        assertThat(solicitud.get("cuotaMensual").decimalValue()).isEqualByComparingTo("936496.68");

        // La ve en "mis solicitudes" y el analista la ve en la bandeja de pendientes.
        HttpResponse<String> mias = enviar("GET", "/api/solicitudes/mias", cliente, null);
        assertThat(mias.statusCode()).isEqualTo(200);
        assertThat(mias.body()).contains(id);
        HttpResponse<String> pendientes = enviar("GET", "/api/solicitudes?estado=PENDIENTE", analista, null);
        assertThat(pendientes.statusCode()).isEqualTo(200);
        assertThat(pendientes.body()).contains(id);

        // El analista aprueba.
        HttpResponse<String> aprobada = enviar("POST", "/api/solicitudes/" + id + "/aprobacion", analista, null);
        assertThat(aprobada.statusCode()).isEqualTo(200);
        assertThat(json.readTree(aprobada.body()).get("estado").asString()).isEqualTo("APROBADA");

        // Un segundo intento de aprobar la misma solicitud es un conflicto de estado.
        HttpResponse<String> repetida = enviar("POST", "/api/solicitudes/" + id + "/aprobacion", analista, null);
        assertThat(repetida.statusCode()).isEqualTo(409);
        assertThat(json.readTree(repetida.body()).get("codigo").asString()).isEqualTo("ESTADO_INVALIDO");

        // El evento llega a la cola de prueba con el message_id igual al eventoId del sobre.
        AtomicReference<Message> recibido = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            Message m = rabbit.receive(cola.getName());
            recibido.set(m);
            return m != null;
        });
        Message mensaje = recibido.get();
        JsonNode sobre = json.readTree(new String(mensaje.getBody(), StandardCharsets.UTF_8));
        assertThat(sobre.get("tipo").asString()).isEqualTo("solicitud.aprobada");
        assertThat(mensaje.getMessageProperties().getMessageId()).isEqualTo(sobre.get("eventoId").asString());
        assertThat(mensaje.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(sobre.get("datos").get("solicitudId").asString()).isEqualTo(id);
        assertThat(sobre.get("datos").get("clienteId").asString()).isEqualTo("CLI-001");
        assertThat(sobre.get("datos").get("monto").decimalValue()).isEqualByComparingTo("10000000.00");
        assertThat(sobre.get("datos").get("plazoMeses").asInt()).isEqualTo(12);
        assertThat(sobre.get("datos").get("tasaEfectivaAnual").decimalValue()).isEqualByComparingTo("24.50");
        assertThat(sobre.get("datos").get("cuotaMensual").decimalValue()).isEqualByComparingTo("936496.68");
    }

    @Test
    void rechazarPublicaElEventoYLaCapacidadDePagoSeValidaAlAprobar() throws Exception {
        Queue cola = colaEnlazada("it.flujo.rechazada", "solicitud.rechazada");
        String cliente = login("cliente2", "cliente123");
        String analista = login("analista1", "analista123");

        // Ingresos bajos: la cuota supera el 30 %, no se puede aprobar (422) pero sí rechazar.
        String id = json.readTree(enviar("POST", "/api/solicitudes", cliente,
                "{\"monto\":10000000,\"plazoMeses\":12,\"ingresosMensuales\":2000000}").body()).get("id").asString();
        HttpResponse<String> sinCapacidad = enviar("POST", "/api/solicitudes/" + id + "/aprobacion", analista, null);
        assertThat(sinCapacidad.statusCode()).isEqualTo(422);
        assertThat(json.readTree(sinCapacidad.body()).get("codigo").asString()).isEqualTo("CAPACIDAD_DE_PAGO_INSUFICIENTE");

        HttpResponse<String> rechazada = enviar("POST", "/api/solicitudes/" + id + "/rechazo", analista,
                "{\"motivo\":\"Ingresos insuficientes\"}");
        assertThat(rechazada.statusCode()).isEqualTo(200);

        AtomicReference<Message> recibido = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            recibido.set(rabbit.receive(cola.getName()));
            return recibido.get() != null;
        });
        JsonNode sobre = json.readTree(new String(recibido.get().getBody(), StandardCharsets.UTF_8));
        assertThat(sobre.get("tipo").asString()).isEqualTo("solicitud.rechazada");
        assertThat(sobre.get("datos").get("motivo").asString()).isEqualTo("Ingresos insuficientes");
    }

    @Test
    void losRolesYLaIdentidadSeRespetan() throws Exception {
        String cliente1 = login("cliente1", "cliente123");
        String cliente2 = login("cliente2", "cliente123");
        String analista = login("analista1", "analista123");

        assertThat(enviar("GET", "/api/solicitudes/mias", null, null).statusCode()).isEqualTo(401);
        assertThat(enviar("GET", "/api/solicitudes/mias", "token-falso", null).statusCode()).isEqualTo(401);
        assertThat(enviar("GET", "/api/solicitudes", cliente1, null).statusCode()).isEqualTo(403);
        assertThat(enviar("POST", "/api/solicitudes", analista,
                "{\"monto\":10000000,\"plazoMeses\":12,\"ingresosMensuales\":4000000}").statusCode()).isEqualTo(403);
        assertThat(enviar("POST", "/api/auth/login", null, "{\"usuario\":\"cliente1\",\"clave\":\"mala\"}")
                .statusCode()).isEqualTo(401);

        // Cada cliente ve solo lo suyo.
        String id1 = json.readTree(enviar("POST", "/api/solicitudes", cliente1,
                "{\"monto\":3000000,\"plazoMeses\":12,\"ingresosMensuales\":5000000}").body()).get("id").asString();
        assertThat(enviar("GET", "/api/solicitudes/mias", cliente1, null).body()).contains(id1);
        assertThat(enviar("GET", "/api/solicitudes/mias", cliente2, null).body()).doesNotContain(id1);

        // 404 para una solicitud inexistente y 422 para un monto fuera de rango.
        assertThat(enviar("POST", "/api/solicitudes/" + java.util.UUID.randomUUID() + "/aprobacion", analista, null)
                .statusCode()).isEqualTo(404);
        assertThat(enviar("POST", "/api/solicitudes", cliente1,
                "{\"monto\":999999,\"plazoMeses\":12,\"ingresosMensuales\":5000000}").statusCode()).isEqualTo(422);
    }

    @Test
    void laSimulacionUsaElCacheDeRedisYElLimiteDePeticionesResponde429() throws Exception {
        // Límite configurado en 3 por minuto por IP (ver IntegracionBase). El resto de las pruebas no simula.
        int exitosas = 0;
        HttpResponse<String> ultima = null;
        for (int i = 0; i < 8; i++) {
            ultima = enviar("GET", "/api/simulaciones?monto=10000000&plazo=12", null, null);
            if (ultima.statusCode() == 200) {
                exitosas++;
                JsonNode simulacion = json.readTree(ultima.body());
                assertThat(simulacion.get("cuotaMensual").decimalValue()).isEqualByComparingTo("936496.68");
                assertThat(simulacion.get("tasaMensual").decimalValue()).isEqualByComparingTo("1.8429");
            }
        }
        // Con 8 peticiones seguidas y límite 3 es seguro ver al menos un 429, aunque el minuto cambie a mitad.
        assertThat(exitosas).isBetween(3, 6);
        assertThat(ultima.statusCode()).isEqualTo(429);
        assertThat(ultima.headers().firstValue("Retry-After")).isPresent();
        JsonNode error = json.readTree(ultima.body());
        assertThat(error.get("codigo").asString()).isEqualTo("LIMITE_EXCEDIDO");

        // La tasa vigente quedó en el caché de Redis y el contador de la IP también.
        Set<String> clavesCache = redis.keys("tasa-vigente*");
        assertThat(clavesCache).isNotEmpty();
        assertThat(redis.keys("rl:simulacion:*")).isNotEmpty();
        assertThat(redis.getExpire(redis.keys("rl:simulacion:*").iterator().next())).isPositive();
    }

    @Test
    void lasSondasDeSaludSonPublicas() throws Exception {
        assertThat(enviar("GET", "/actuator/health/liveness", null, null).statusCode()).isEqualTo(200);
        assertThat(enviar("GET", "/actuator/health/readiness", null, null).statusCode()).isEqualTo(200);
        assertThat(enviar("GET", "/actuator/env", null, null).statusCode()).isIn(401, 404);
    }
}
