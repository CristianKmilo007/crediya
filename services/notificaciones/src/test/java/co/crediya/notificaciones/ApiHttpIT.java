package co.crediya.notificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Integración de la API HTTP con el servidor real (Tomcat en un puerto aleatorio), PostgreSQL y RabbitMQ reales.
 *
 * <p>Prueba lo que {@code MockMvc} no puede: el recorrido completo (token, base de datos, orden y límite) y el
 * comportamiento del contenedor, como el rechazo de direcciones por el cortafuegos de Spring Security.
 */
class ApiHttpIT extends IntegracionBase {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

    // ---- GET /api/notificaciones ----

    @Test
    @DisplayName("GET devuelve solo las notificaciones del cliente del token, la más reciente primero y como máximo 100")
    void consulta() throws Exception {
        String ana = clienteUnico("H1");
        String luis = clienteUnico("H1b");
        // Se insertan en desorden: el orden de la respuesta no depende del orden de inserción.
        List<Integer> orden = new ArrayList<>();
        for (int i = 0; i < 105; i++) {
            orden.add(i);
        }
        Collections.shuffle(orden, new java.util.Random(7));
        for (int i : orden) {
            insertarNotificacion(ana, "PAGO_APLICADO", "pago " + i, BASE.plusSeconds(i));
        }
        insertarNotificacion(luis, "SOLICITUD_RECHAZADA", "de Luis 1", BASE);
        insertarNotificacion(luis, "SOLICITUD_APROBADA", "de Luis 2", BASE.plusSeconds(60));

        Respuesta deAna = enviar("GET", "/api/notificaciones", tokenCliente(ana));
        Respuesta deLuis = enviar("GET", "/api/notificaciones", tokenCliente(luis));

        assertThat(deAna.estado()).isEqualTo(200);
        assertThat(deAna.tipoDeContenido()).startsWith("application/json");
        assertThat(deAna.json().size()).isEqualTo(100);
        assertThat(deAna.json().get(0).get("mensaje").asString()).isEqualTo("pago 104");
        assertThat(deAna.json().get(99).get("mensaje").asString()).isEqualTo("pago 5");
        for (JsonNode n : deAna.json()) {
            assertThat(n.get("mensaje").asString()).startsWith("pago ");
            assertThat(n.get("tipo").asString()).isEqualTo("PAGO_APLICADO");
            assertThat(n.has("id")).isTrue();
            assertThat(n.get("ocurridoEn").asString()).endsWith("Z");
            assertThat(n.size()).isEqualTo(4);
        }
        assertThat(deLuis.json().size()).isEqualTo(2);
        assertThat(deLuis.json().get(0).get("mensaje").asString()).isEqualTo("de Luis 2");
        assertThat(deLuis.json().get(1).get("tipo").asString()).isEqualTo("SOLICITUD_RECHAZADA");
    }

    @Test
    @DisplayName("el orden es el del momento del hecho (ocurridoEn), no el de llegada del evento")
    void ordenPorOcurridoEn() throws Exception {
        String cliente = clienteUnico("H2");
        UUID tardio = UUID.randomUUID();
        UUID temprano = UUID.randomUUID();
        String datos = "{\"creditoId\":\"c-1\",\"solicitudId\":\"s-1\",\"clienteId\":\"" + cliente + "\",\"monto\":1000000.00}";

        // Llega primero el hecho más reciente, después el más antiguo.
        publicar("credito.desembolsado", tardio, sobre(tardio, "credito.desembolsado", "2026-12-17T12:00:00Z", datos));
        esperarFila(tardio);
        publicar("credito.desembolsado", temprano, sobre(temprano, "credito.desembolsado", "2026-12-17T10:00:00Z", datos));
        esperarFila(temprano);

        Respuesta r = enviar("GET", "/api/notificaciones", tokenCliente(cliente));

        assertThat(r.json().size()).isEqualTo(2);
        assertThat(r.json().get(0).get("ocurridoEn").asString()).isEqualTo("2026-12-17T12:00:00Z");
        assertThat(r.json().get(1).get("ocurridoEn").asString()).isEqualTo("2026-12-17T10:00:00Z");
    }

    @Test
    @DisplayName("un cliente sin notificaciones recibe una lista vacía")
    void sinNotificaciones() throws Exception {
        Respuesta r = enviar("GET", "/api/notificaciones", tokenCliente(clienteUnico("H3")));

        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.json().size()).isZero();
    }

    // ---- Sondas públicas ----

    @Test
    @DisplayName("las sondas de Actuator (liveness, readiness, info) son públicas")
    void sondasPublicas() throws Exception {
        assertThat(enviar("GET", "/actuator/health/liveness", null).estado()).isEqualTo(200);
        assertThat(enviar("GET", "/actuator/health/readiness", null).estado()).isEqualTo(200);
        assertThat(enviar("GET", "/actuator/info", null).estado()).isEqualTo(200);
    }

    // ---- Cortafuegos de Spring Security ----

    @Test
    @DisplayName("una dirección rechazada por el cortafuegos (;) responde 400 DATOS_INVALIDOS con y sin token, no 401")
    void direccionRechazadaPorElCortafuegos() throws Exception {
        String[] rutas = {"/api/notificaciones;x=1", "/api/notificaciones;jsessionid=abc", "/api/otra-ruta;x=1"};
        for (String ruta : rutas) {
            for (String token : new String[] {null, tokenCliente("CLI-001")}) {
                Respuesta r = enviar("GET", ruta, token);

                assertThat(r.estado()).as(ruta + " con token=" + (token != null)).isEqualTo(400);
                assertThat(r.tipoDeContenido()).startsWith("application/json");
                assertThat(r.json().get("codigo").asString()).isEqualTo("DATOS_INVALIDOS");
                assertThat(r.json().get("mensaje").isString()).isTrue();
                assertThat(r.json().get("detalles").isArray()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("una ruta normal sin token sigue respondiendo 401 y una desconocida con token 403")
    void rutasNormales() throws Exception {
        assertThat(enviar("GET", "/api/notificaciones", null).estado()).isEqualTo(401);
        assertThat(enviar("GET", "/api/otra-ruta", tokenCliente("CLI-001")).estado()).isEqualTo(403);
        assertThat(enviar("POST", "/api/notificaciones", tokenCliente("CLI-001")).estado()).isEqualTo(405);
    }
}
