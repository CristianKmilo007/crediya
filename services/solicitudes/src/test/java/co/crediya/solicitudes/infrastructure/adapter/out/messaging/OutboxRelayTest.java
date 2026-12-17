package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Prueba unitaria del relay con RabbitMQ simulado: comprueba qué pasa con una fila cuando el broker la rechaza
 * (nack) o no confirma a tiempo, sin levantar contenedores. Está en el mismo paquete porque el relay no es público.
 */
class OutboxRelayTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");

    private final OutboxEventoJpaRepository repositorio = mock(OutboxEventoJpaRepository.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private OutboxRelay relay;

    @BeforeEach
    void preparar() {
        PlatformTransactionManager gestor = mock(PlatformTransactionManager.class);
        when(gestor.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        // Espera de confirmación muy corta para que la prueba de "sin confirmación" no tarde.
        OutboxProperties propiedades = new OutboxProperties(true, 1000, 50, Duration.ofMillis(50), Duration.ofDays(7),
                3_600_000);
        relay = new OutboxRelay(repositorio, rabbit, new TransactionTemplate(gestor), propiedades,
                Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private OutboxEventoEntity filaPendiente() {
        OutboxEventoEntity fila = new OutboxEventoEntity();
        fila.id = UUID.randomUUID();
        fila.tipo = "solicitud.aprobada";
        fila.ocurridoEn = AHORA.minusSeconds(30);
        fila.datos = "{\"monto\":291234.50}";
        fila.proximoIntento = Instant.EPOCH;
        return fila;
    }

    /** Hace que el broker responda a cada envío con la confirmación dada (ack o nack). */
    private void brokerResponde(boolean ack, String motivo) {
        doAnswer(invocacion -> {
            CorrelationData correlacion = invocacion.getArgument(3);
            correlacion.getFuture().complete(new CorrelationData.Confirm(ack, motivo));
            return null;
        }).when(rabbit).send(eq("crediya.eventos"), any(String.class), any(Message.class), any(CorrelationData.class));
    }

    @Test
    @DisplayName("un nack del broker deja la fila sin publicar y programa el reintento")
    void nackDejaLaFilaPendienteConEspera() {
        OutboxEventoEntity fila = filaPendiente();
        when(repositorio.bloquearPendientes(anyInt())).thenReturn(List.of(fila));
        brokerResponde(false, "cola llena");

        relay.reenviarPendientes();

        assertThat(fila.publicadoEn).isNull();
        assertThat(fila.intentos).isEqualTo(1);
        assertThat(fila.proximoIntento).isEqualTo(AHORA.plusSeconds(2));
    }

    @Test
    @DisplayName("sin confirmación a tiempo la fila queda sin publicar, con reintento programado, y el lote se detiene")
    void sinConfirmacionProgramaElReintentoYDetieneElLote() {
        OutboxEventoEntity primera = filaPendiente();
        OutboxEventoEntity segunda = filaPendiente();
        when(repositorio.bloquearPendientes(anyInt())).thenReturn(List.of(primera, segunda));
        // El broker nunca completa la confirmación: la espera vence.

        relay.reenviarPendientes();

        assertThat(primera.publicadoEn).isNull();
        assertThat(primera.intentos).isEqualTo(1);
        assertThat(primera.proximoIntento).isEqualTo(AHORA.plusSeconds(2));
        // La segunda ni se intentó: el broker parece lento o caído.
        assertThat(segunda.intentos).isZero();
        assertThat(segunda.proximoIntento).isEqualTo(Instant.EPOCH);
    }

    @Test
    @DisplayName("la espera crece 2, 4, 8... y no pasa de 60 segundos")
    void esperaExponencialConTope() {
        OutboxEventoEntity fila = filaPendiente();
        when(repositorio.bloquearPendientes(anyInt())).thenReturn(List.of(fila));
        brokerResponde(false, "rechazado");

        long[] esperadas = {2, 4, 8, 16, 32, 60, 60};
        for (long esperada : esperadas) {
            relay.reenviarPendientes();
            assertThat(fila.proximoIntento).isEqualTo(AHORA.plusSeconds(esperada));
        }
        assertThat(fila.intentos).isEqualTo(esperadas.length);
    }

    @Test
    @DisplayName("un ack sin mensaje devuelto marca la fila como publicada")
    void ackMarcaLaFilaComoPublicada() {
        OutboxEventoEntity fila = filaPendiente();
        when(repositorio.bloquearPendientes(anyInt())).thenReturn(List.of(fila));
        brokerResponde(true, null);

        relay.reenviarPendientes();

        assertThat(fila.publicadoEn).isEqualTo(AHORA);
        assertThat(fila.intentos).isZero();
    }
}
