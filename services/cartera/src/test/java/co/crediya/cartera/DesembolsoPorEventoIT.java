package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import tools.jackson.databind.JsonNode;

/**
 * Integración del consumo de {@code solicitud.aprobada} con PostgreSQL y RabbitMQ reales (Testcontainers): el evento
 * crea el crédito con su calendario, publica {@code credito.desembolsado}, es idempotente y los mensajes inválidos
 * terminan en la cola de mensajes muertos. Se ejecuta con {@code ./mvnw verify} (los *IT los corre Failsafe).
 */
class DesembolsoPorEventoIT extends IntegracionBase {

    @Test
    @DisplayName("las migraciones crean las tablas del servicio")
    void migraciones() {
        List<String> tablas = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

        assertThat(tablas).contains("creditos", "cuotas", "movimientos", "outbox_eventos", "eventos_procesados",
                "flyway_schema_history");
    }

    @Test
    @DisplayName("solicitud.aprobada crea el crédito con su calendario (capitales = monto) y publica credito.desembolsado")
    void creaElCreditoYPublicaElEvento() {
        Queue cola = colaEnlazada("it.desembolsado", "credito.desembolsado");
        UUID solicitudId = UUID.randomUUID();
        publicarAprobada(UUID.randomUUID(), sobreAprobada(UUID.randomUUID(), solicitudId, "CLI-IT-1", "10000000.00",
                12, "936496.68"));

        // El oyente consumió el evento: hay un crédito y la cola de prueba recibe credito.desembolsado.
        Message mensaje = esperarMensaje(cola.getName(), solicitudId.toString());
        JsonNode sobre = leer(mensaje);
        assertThat(mensaje.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(mensaje.getMessageProperties().getMessageId()).isEqualTo(sobre.get("eventoId").asString());
        assertThat(sobre.get("tipo").asString()).isEqualTo("credito.desembolsado");
        JsonNode datos = sobre.get("datos");
        assertThat(datos.get("clienteId").asString()).isEqualTo("CLI-IT-1");
        assertThat(datos.get("solicitudId").asString()).isEqualTo(solicitudId.toString());
        assertThat(datos.get("monto").decimalValue()).isEqualByComparingTo("10000000.00");
        assertThat(new String(mensaje.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"monto\":10000000.00");

        UUID creditoId = jdbc.queryForObject("SELECT id FROM creditos WHERE solicitud_id = ?", UUID.class, solicitudId);
        assertThat(datos.get("creditoId").asString()).isEqualTo(creditoId.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuotas WHERE credito_id = ?", Integer.class, creditoId))
                .isEqualTo(12);
        BigDecimal sumaCapitales = jdbc.queryForObject("SELECT sum(capital) FROM cuotas WHERE credito_id = ?",
                BigDecimal.class, creditoId);
        assertThat(sumaCapitales).isEqualByComparingTo("10000000.00");
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM creditos WHERE id = ?", BigDecimal.class, creditoId))
                .isEqualByComparingTo("10000000.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'DESEMBOLSO'",
                Integer.class, creditoId)).isEqualTo(1);

        // El relay marcó la fila de la bandeja como publicada.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM outbox_eventos WHERE id = ?::uuid AND publicado_en IS NOT NULL",
                Integer.class, sobre.get("eventoId").asString())).isEqualTo(1));
    }

    @Test
    @DisplayName("el mismo evento (mismo eventoId) entregado dos veces crea un solo crédito")
    void eventoRepetido() {
        UUID eventoId = UUID.randomUUID();
        UUID solicitudId = UUID.randomUUID();
        String cuerpo = sobreAprobada(eventoId, solicitudId, "CLI-IT-2", "5000000.00", 6, "896000.00");

        publicarAprobada(eventoId, cuerpo);
        publicarAprobada(eventoId, cuerpo);

        await().atMost(Duration.ofSeconds(20)).until(() -> contar("eventos_procesados", "evento_id", eventoId) == 1);
        // Se da tiempo a que la segunda entrega se procese (y se ignore): durante 2 s el conteo debe seguir en 1.
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10))
                .until(() -> contar("creditos", "solicitud_id", solicitudId) == 1);
        assertThat(contar("creditos", "solicitud_id", solicitudId)).isEqualTo(1);
        assertThat(contar("eventos_procesados", "evento_id", eventoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("otra aprobación (otro eventoId) de la misma solicitud tampoco crea un segundo crédito")
    void mismaSolicitudConOtroEvento() {
        UUID solicitudId = UUID.randomUUID();
        UUID primero = UUID.randomUUID();
        UUID segundo = UUID.randomUUID();

        publicarAprobada(primero, sobreAprobada(primero, solicitudId, "CLI-IT-3", "5000000.00", 6, "896000.00"));
        await().atMost(Duration.ofSeconds(20)).until(() -> contar("creditos", "solicitud_id", solicitudId) == 1);
        publicarAprobada(segundo, sobreAprobada(segundo, solicitudId, "CLI-IT-3", "5000000.00", 6, "896000.00"));

        await().atMost(Duration.ofSeconds(20)).until(() -> contar("eventos_procesados", "evento_id", segundo) == 1);
        assertThat(contar("creditos", "solicitud_id", solicitudId)).isEqualTo(1);
    }

    @Test
    @DisplayName("un mensaje mal formado termina en cartera.solicitud-aprobada.dlq y no bloquea la cola")
    void mensajeMalFormadoVaALaDlq() {
        UUID id = UUID.randomUUID();
        String venenoso = "esto no es json " + id;

        publicarAprobada(id, venenoso);

        Message muerto = esperarMensaje("cartera.solicitud-aprobada.dlq", id.toString());
        assertThat(new String(muerto.getBody(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(venenoso);
        // x-death registra por qué murió: la cola de origen y el motivo "rejected".
        assertThat(muerto.getMessageProperties().getXDeathHeader()).isNotEmpty();
        java.util.Map<String, ?> muerte = muerto.getMessageProperties().getXDeathHeader().get(0);
        assertThat(String.valueOf(muerte.get("reason"))).isEqualTo("rejected");
        assertThat(String.valueOf(muerte.get("queue"))).isEqualTo("cartera.solicitud-aprobada");
    }

    @Test
    @DisplayName("un evento con datos inválidos (plazo 0) también va a la DLQ y no crea crédito")
    void datosInvalidosVanALaDlq() {
        UUID eventoId = UUID.randomUUID();
        UUID solicitudId = UUID.randomUUID();

        publicarAprobada(eventoId, sobreAprobada(eventoId, solicitudId, "CLI-IT-4", "5000000.00", 0, "896000.00"));

        esperarMensaje("cartera.solicitud-aprobada.dlq", solicitudId.toString());
        assertThat(contar("creditos", "solicitud_id", solicitudId)).isZero();
        // La transacción se deshizo: el eventoId no quedó registrado como procesado.
        assertThat(contar("eventos_procesados", "evento_id", eventoId)).isZero();
    }

    @Test
    @DisplayName("un mensaje que siempre falla se entrega exactamente 3 veces al caso de uso antes de llegar a la DLQ")
    void exactamenteTresIntentos() throws Exception {
        UUID eventoId = UUID.randomUUID();
        UUID solicitudId = UUID.randomUUID();

        publicarAprobada(eventoId, sobreAprobada(eventoId, solicitudId, "CLI-IT-6", "5000000.00", 0, "896000.00"));

        esperarMensaje("cartera.solicitud-aprobada.dlq", solicitudId.toString());
        // El mensaje ya está en la DLQ: los intentos terminaron. Se espera un poco más por si hubiera un cuarto.
        Thread.sleep(1500);
        assertThat(GanchosDePrueba.entregas(eventoId)).isEqualTo(3);
    }

    @Test
    @DisplayName("un evento corrupto con plazoMeses 100000 va a la DLQ y no crea crédito (defensa del dominio)")
    void plazoGiganteVaALaDlq() {
        UUID eventoId = UUID.randomUUID();
        UUID solicitudId = UUID.randomUUID();

        publicarAprobada(eventoId, sobreAprobada(eventoId, solicitudId, "CLI-IT-5", "5000000.00", 100000, "896000.00"));

        Message muerto = esperarMensaje("cartera.solicitud-aprobada.dlq", solicitudId.toString());
        assertThat(String.valueOf(muerto.getMessageProperties().getXDeathHeader().get(0).get("reason")))
                .isEqualTo("rejected");
        assertThat(contar("creditos", "solicitud_id", solicitudId)).isZero();
        assertThat(contar("eventos_procesados", "evento_id", eventoId)).isZero();
    }

    private int contar(String tabla, String columna, UUID valor) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabla + " WHERE " + columna + " = ?", Integer.class, valor);
    }
}
