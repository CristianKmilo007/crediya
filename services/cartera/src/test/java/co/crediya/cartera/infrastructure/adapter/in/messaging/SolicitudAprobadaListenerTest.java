package co.crediya.cartera.infrastructure.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase.Comando;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

/** Pruebas de la traducción del sobre JSON del evento al comando del caso de uso (sin RabbitMQ). */
class SolicitudAprobadaListenerTest {

    private final DesembolsarCreditoUseCase caso = mock(DesembolsarCreditoUseCase.class);
    private final SolicitudAprobadaListener listener = new SolicitudAprobadaListener(caso, JsonMapper.builder().build());

    private static String sobre(String eventoId, String solicitudId, String monto, String plazo) {
        return "{\"eventoId\":\"" + eventoId + "\",\"tipo\":\"solicitud.aprobada\",\"ocurridoEn\":\"2026-12-17T10:00:00Z\","
                + "\"datos\":{\"solicitudId\":\"" + solicitudId + "\",\"clienteId\":\"CLI-001\",\"monto\":" + monto
                + ",\"plazoMeses\":" + plazo + ",\"tasaEfectivaAnual\":24.50,\"cuotaMensual\":936496.68}}";
    }

    private static Message mensaje(String cuerpo) {
        return MessageBuilder.withBody(cuerpo.getBytes(StandardCharsets.UTF_8)).build();
    }

    @Test
    @DisplayName("convierte el sobre en un comando con tipos del dominio, sin perder decimales")
    void convierte() {
        UUID eventoId = UUID.randomUUID();
        UUID solicitudId = UUID.randomUUID();
        when(caso.desembolsar(any())).thenReturn(DesembolsarCreditoUseCase.Resultado.DESEMBOLSADO);

        listener.recibir(mensaje(sobre(eventoId.toString(), solicitudId.toString(), "10000000.00", "12")));

        ArgumentCaptor<Comando> captor = ArgumentCaptor.forClass(Comando.class);
        verify(caso).desembolsar(captor.capture());
        Comando c = captor.getValue();
        assertThat(c.eventoId()).isEqualTo(eventoId);
        assertThat(c.solicitudId().valor()).isEqualTo(solicitudId);
        assertThat(c.clienteId().valor()).isEqualTo("CLI-001");
        assertThat(c.monto().valor()).isEqualByComparingTo("10000000.00");
        assertThat(c.plazoMeses()).isEqualTo(12);
        assertThat(c.tasa().efectivaAnualPorcentaje()).isEqualByComparingTo("24.50");
        assertThat(c.cuotaMensual().valor()).isEqualByComparingTo("936496.68");
    }

    @Test
    @DisplayName("un mensaje mal formado lanza excepción (los reintentos y la DLQ la manejan)")
    void mensajeMalFormado() {
        assertThatThrownBy(() -> listener.recibir(mensaje("esto no es json"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> listener.recibir(mensaje("{}"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("faltan datos, el eventoId no es un UUID o el monto no es numérico: lanza excepción")
    void datosInvalidos() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> listener.recibir(mensaje(sobre("no-es-uuid", id.toString(), "1000000.00", "12"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> listener.recibir(mensaje(sobre(id.toString(), id.toString(), "\"mucho\"", "12"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> listener.recibir(mensaje(sobre(id.toString(), id.toString(), "1000000.00", "12.5"))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
