package co.crediya.notificaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import co.crediya.notificaciones.GanchosDePrueba.SmsEnviado;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;

/**
 * Integración del consumo de eventos con PostgreSQL y RabbitMQ reales (Testcontainers): cada evento conocido crea una
 * notificación y un SMS, la entrega repetida no duplica nada, los datos inválidos terminan en la cola de mensajes
 * muertos tras 3 intentos y un tipo desconocido se ignora. Se ejecuta con {@code ./mvnw verify} (los *IT los corre
 * Failsafe).
 */
class EventosIT extends IntegracionBase {

    private static final String DLQ = "notificaciones.eventos.dlq";
    private static final String CUANDO = "2026-12-17T10:00:00Z";

    private Map<String, Object> fila(UUID eventoId) {
        return jdbc.queryForMap("SELECT cliente_id, tipo, mensaje, ocurrido_en FROM notificaciones WHERE evento_id = ?",
                eventoId);
    }

    private static String datosDesembolso(String cliente) {
        return "{\"creditoId\":\"c-1\",\"solicitudId\":\"s-1\",\"clienteId\":\"" + cliente + "\",\"monto\":2500000.50}";
    }

    @Test
    @DisplayName("solicitud.aprobada crea la notificación del cliente con el texto del dominio y envía un SMS")
    void solicitudAprobada() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E1");

        publicar("solicitud.aprobada", eventoId, sobre(eventoId, "solicitud.aprobada", CUANDO,
                "{\"solicitudId\":\"s-1\",\"clienteId\":\"" + cliente + "\",\"monto\":10000000.00,\"plazoMeses\":12,"
                        + "\"tasaEfectivaAnual\":24.50,\"cuotaMensual\":512345.67}"));

        esperarFila(eventoId);
        Map<String, Object> f = fila(eventoId);
        assertThat(f.get("cliente_id")).isEqualTo(cliente);
        assertThat(f.get("tipo")).isEqualTo("SOLICITUD_APROBADA");
        assertThat(f.get("mensaje"))
                .isEqualTo("Su solicitud de crédito por $10.000.000,00 fue aprobada. Cuota mensual: $512.345,67.");
        assertThat(((Timestamp) f.get("ocurrido_en")).toInstant()).isEqualTo(Instant.parse(CUANDO));
        await().atMost(Duration.ofSeconds(5)).until(() -> GanchosDePrueba.smsDe(cliente).size() == 1);
        assertThat(GanchosDePrueba.smsDe(cliente).get(0).texto()).isEqualTo(f.get("mensaje"));
    }

    @Test
    @DisplayName("solicitud.rechazada crea la notificación con el motivo")
    void solicitudRechazada() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E2");

        publicar("solicitud.rechazada", eventoId, sobre(eventoId, "solicitud.rechazada", CUANDO,
                "{\"solicitudId\":\"s-1\",\"clienteId\":\"" + cliente + "\",\"motivo\":\"Ingresos insuficientes\"}"));

        esperarFila(eventoId);
        Map<String, Object> f = fila(eventoId);
        assertThat(f.get("cliente_id")).isEqualTo(cliente);
        assertThat(f.get("tipo")).isEqualTo("SOLICITUD_RECHAZADA");
        assertThat(f.get("mensaje")).isEqualTo("Su solicitud de crédito fue rechazada. Motivo: Ingresos insuficientes");
    }

    @Test
    @DisplayName("credito.desembolsado crea la notificación con el monto")
    void creditoDesembolsado() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E3");

        publicar("credito.desembolsado", eventoId,
                sobre(eventoId, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));

        esperarFila(eventoId);
        Map<String, Object> f = fila(eventoId);
        assertThat(f.get("cliente_id")).isEqualTo(cliente);
        assertThat(f.get("tipo")).isEqualTo("CREDITO_DESEMBOLSADO");
        assertThat(f.get("mensaje")).isEqualTo("Su crédito por $2.500.000,50 fue desembolsado.");
    }

    @Test
    @DisplayName("pago.aplicado crea la notificación con la cuota, el valor y el saldo")
    void pagoAplicado() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E4");

        publicar("pago.aplicado", eventoId, sobre(eventoId, "pago.aplicado", CUANDO,
                "{\"creditoId\":\"c-1\",\"clienteId\":\"" + cliente + "\",\"numeroCuota\":3,\"valor\":936496.68,"
                        + "\"saldoPendiente\":6000000.00}"));

        esperarFila(eventoId);
        Map<String, Object> f = fila(eventoId);
        assertThat(f.get("cliente_id")).isEqualTo(cliente);
        assertThat(f.get("tipo")).isEqualTo("PAGO_APLICADO");
        assertThat(f.get("mensaje"))
                .isEqualTo("Recibimos su pago de la cuota 3 por $936.496,68. Saldo pendiente: $6.000.000,00.");
    }

    @Test
    @DisplayName("el SMS se envía después de guardar y confirmar la notificación (la fila ya se ve desde otra conexión)")
    void smsDespuesDelCommit() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E5");
        List<Integer> filasVistasAlEnviar = new CopyOnWriteArrayList<>();
        GanchosDePrueba.antesDeEnviarSms((SmsEnviado sms) -> {
            if (sms.clienteId().equals(cliente)) {
                filasVistasAlEnviar.add(jdbc.queryForObject(
                        "SELECT count(*) FROM notificaciones WHERE cliente_id = ?", Integer.class, cliente));
            }
        });

        publicar("credito.desembolsado", eventoId, sobre(eventoId, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));

        await().atMost(Duration.ofSeconds(20)).until(() -> !filasVistasAlEnviar.isEmpty());
        assertThat(filasVistasAlEnviar).containsExactly(1);
    }

    @Test
    @DisplayName("el mismo eventoId entregado dos veces da una sola fila y un solo SMS")
    void eventoRepetido() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E6");
        String cuerpo = sobre(eventoId, "credito.desembolsado", CUANDO, datosDesembolso(cliente));

        publicar("credito.desembolsado", eventoId, cuerpo);
        publicar("credito.desembolsado", eventoId, cuerpo);
        // La cola entrega en orden a un solo consumidor: cuando la fila "centinela" existe, las dos entregas anteriores
        // ya se procesaron (la segunda, ignorada).
        UUID centinela = UUID.randomUUID();
        publicar("credito.desembolsado", centinela,
                sobre(centinela, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));
        esperarFila(centinela);

        assertThat(contarPorEvento(eventoId)).isEqualTo(1);
        assertThat(GanchosDePrueba.entregas(eventoId)).isEqualTo(2);
        assertThat(GanchosDePrueba.smsDe(cliente)).hasSize(2); // uno del evento repetido y otro del centinela
    }

    @Test
    @DisplayName("si el SMS falla, la notificación queda guardada y el mensaje no va a la DLQ ni se reintenta")
    void falloDelSms() {
        UUID eventoId = UUID.randomUUID();
        String cliente = clienteUnico("E7");
        GanchosDePrueba.fallarElProximoSms(new IllegalStateException("proveedor de SMS caído"));

        publicar("credito.desembolsado", eventoId, sobre(eventoId, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));

        esperarFila(eventoId);
        // Un centinela posterior prueba que el mensaje con el SMS fallido ya se confirmó (no quedó reintentándose).
        UUID centinela = UUID.randomUUID();
        publicar("credito.desembolsado", centinela,
                sobre(centinela, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));
        esperarFila(centinela);
        assertThat(GanchosDePrueba.entregas(eventoId)).isEqualTo(1);
        assertThat(GanchosDePrueba.smsDe(cliente)).hasSize(2);
        assertThat(contarPorEvento(eventoId)).isEqualTo(1);
    }

    @Test
    @DisplayName("un evento conocido con datos inválidos va a la DLQ tras exactamente 3 intentos y no crea notificación")
    void datosInvalidosVanALaDlq() throws Exception {
        UUID eventoId = UUID.randomUUID();
        // El clienteId de 21 caracteres no es válido: el oyente lanza en cada intento.
        String cliente = "C".repeat(21);

        publicar("credito.desembolsado", eventoId, sobre(eventoId, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));

        Message muerto = esperarMensaje(DLQ, eventoId.toString());
        assertThat(new String(muerto.getBody(), StandardCharsets.UTF_8)).contains(cliente);
        // x-death registra por qué murió: la cola de origen y el motivo "rejected".
        Map<String, ?> muerte = muerto.getMessageProperties().getXDeathHeader().get(0);
        assertThat(String.valueOf(muerte.get("reason"))).isEqualTo("rejected");
        assertThat(String.valueOf(muerte.get("queue"))).isEqualTo("notificaciones.eventos");
        // El mensaje ya está en la DLQ: los intentos terminaron. Se espera un poco más por si hubiera un cuarto.
        Thread.sleep(1500);
        assertThat(GanchosDePrueba.entregas(eventoId)).isEqualTo(3);
        assertThat(contarPorEvento(eventoId)).isZero();
    }

    @Test
    @DisplayName("un mensaje que no es JSON también termina en la DLQ y no bloquea la cola")
    void mensajeMalFormado() {
        UUID id = UUID.randomUUID();
        String venenoso = "esto no es json " + id;

        publicar("pago.aplicado", id, venenoso);

        Message muerto = esperarMensaje(DLQ, id.toString());
        assertThat(new String(muerto.getBody(), StandardCharsets.UTF_8)).isEqualTo(venenoso);
    }

    @Test
    @DisplayName("un tipo desconocido que coincide con un comodín se ignora: sin fila, sin SMS y sin llegar a la DLQ")
    void tipoDesconocido() {
        UUID desconocido = UUID.randomUUID();
        String cliente = clienteUnico("E8");

        // "pago.reversado" coincide con el enlace pago.* pero no es un evento que el servicio conozca.
        publicar("pago.reversado", desconocido, sobre(desconocido, "pago.reversado", CUANDO,
                "{\"clienteId\":\"" + cliente + "\",\"lo\":\"que sea\"}"));
        UUID centinela = UUID.randomUUID();
        publicar("credito.desembolsado", centinela,
                sobre(centinela, "credito.desembolsado", CUANDO, datosDesembolso(cliente)));
        esperarFila(centinela);

        assertThat(GanchosDePrueba.entregas(desconocido)).isEqualTo(1);
        assertThat(contarPorEvento(desconocido)).isZero();
        assertThat(GanchosDePrueba.smsDe(cliente)).hasSize(1); // solo el del centinela
        // Se vacía la DLQ: ningún mensaje restante (de esta u otras pruebas) puede ser el del tipo desconocido.
        Message m;
        while ((m = rabbit.receive(DLQ)) != null) {
            assertThat(new String(m.getBody(), StandardCharsets.UTF_8)).doesNotContain(desconocido.toString());
        }
    }
}
