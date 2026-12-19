package co.crediya.notificaciones.infrastructure.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase;
import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase.Resultado;
import co.crediya.notificaciones.domain.Notificacion;
import co.crediya.notificaciones.domain.TipoNotificacion;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

/** Pruebas de la traducción del sobre JSON del evento a la notificación del dominio (sin RabbitMQ). */
class EventoListenerTest {

    private static final String EVENTO = "11111111-1111-1111-1111-111111111111";

    private final RegistrarNotificacionUseCase caso = mock(RegistrarNotificacionUseCase.class);
    private final EventoListener listener = new EventoListener(caso, JsonMapper.builder().build());

    private static String sobre(String tipo, String datos) {
        return "{\"eventoId\":\"" + EVENTO + "\",\"tipo\":\"" + tipo + "\",\"ocurridoEn\":\"2026-12-17T10:00:00Z\","
                + "\"datos\":" + datos + "}";
    }

    private static Message mensaje(String cuerpo) {
        return MessageBuilder.withBody(cuerpo.getBytes(StandardCharsets.UTF_8)).build();
    }

    private Notificacion convertir(String cuerpo) {
        return listener.convertir(cuerpo).orElseThrow();
    }

    private static final String APROBADA = "{\"solicitudId\":\"s-1\",\"clienteId\":\"CLI-001\",\"monto\":10000000.00,"
            + "\"plazoMeses\":12,\"tasaEfectivaAnual\":24.50,\"cuotaMensual\":512345.67}";
    private static final String RECHAZADA = "{\"solicitudId\":\"s-1\",\"clienteId\":\"CLI-001\","
            + "\"motivo\":\"Ingresos insuficientes\"}";
    private static final String DESEMBOLSADO = "{\"creditoId\":\"c-1\",\"solicitudId\":\"s-1\",\"clienteId\":\"CLI-001\","
            + "\"monto\":10000000.00}";
    private static final String PAGO = "{\"creditoId\":\"c-1\",\"clienteId\":\"CLI-001\",\"numeroCuota\":3,"
            + "\"valor\":936496.68,\"saldoPendiente\":6000000.00}";

    @Test
    @DisplayName("solicitud.aprobada -> SOLICITUD_APROBADA con el texto del dominio")
    void aprobada() {
        Notificacion n = convertir(sobre("solicitud.aprobada", APROBADA));

        assertThat(n.tipo()).isEqualTo(TipoNotificacion.SOLICITUD_APROBADA);
        assertThat(n.mensaje())
                .isEqualTo("Su solicitud de crédito por $10.000.000,00 fue aprobada. Cuota mensual: $512.345,67.");
        assertThat(n.clienteId().valor()).isEqualTo("CLI-001");
        assertThat(n.eventoId()).isEqualTo(UUID.fromString(EVENTO));
        assertThat(n.ocurridoEn()).isEqualTo(Instant.parse("2026-12-17T10:00:00Z"));
    }

    @Test
    @DisplayName("solicitud.rechazada -> SOLICITUD_RECHAZADA con el motivo")
    void rechazada() {
        Notificacion n = convertir(sobre("solicitud.rechazada", RECHAZADA));

        assertThat(n.tipo()).isEqualTo(TipoNotificacion.SOLICITUD_RECHAZADA);
        assertThat(n.mensaje()).isEqualTo("Su solicitud de crédito fue rechazada. Motivo: Ingresos insuficientes");
    }

    @Test
    @DisplayName("credito.desembolsado -> CREDITO_DESEMBOLSADO")
    void desembolsado() {
        Notificacion n = convertir(sobre("credito.desembolsado", DESEMBOLSADO));

        assertThat(n.tipo()).isEqualTo(TipoNotificacion.CREDITO_DESEMBOLSADO);
        assertThat(n.mensaje()).isEqualTo("Su crédito por $10.000.000,00 fue desembolsado.");
    }

    @Test
    @DisplayName("pago.aplicado -> PAGO_APLICADO")
    void pagoAplicado() {
        Notificacion n = convertir(sobre("pago.aplicado", PAGO));

        assertThat(n.tipo()).isEqualTo(TipoNotificacion.PAGO_APLICADO);
        assertThat(n.mensaje())
                .isEqualTo("Recibimos su pago de la cuota 3 por $936.496,68. Saldo pendiente: $6.000.000,00.");
    }

    @Test
    @DisplayName("un tipo desconocido se ignora (sin excepción y sin llamar al caso de uso), aunque sus datos sean raros")
    void tipoDesconocido() {
        assertThat(listener.convertir(sobre("pago.reversado", "{\"cualquier\":\"cosa\"}"))).isEmpty();

        listener.recibir(mensaje(sobre("solicitud.cancelada", "[]")));

        verifyNoInteractions(caso);
    }

    @Test
    @DisplayName("un evento conocido se entrega al caso de uso una sola vez")
    void entregaAlCasoDeUso() {
        when(caso.registrar(any())).thenReturn(Resultado.REGISTRADA);

        listener.recibir(mensaje(sobre("pago.aplicado", PAGO)));

        ArgumentCaptor<Notificacion> captor = ArgumentCaptor.forClass(Notificacion.class);
        verify(caso).registrar(captor.capture());
        assertThat(captor.getValue().tipo()).isEqualTo(TipoNotificacion.PAGO_APLICADO);
    }

    @Test
    @DisplayName("un evento duplicado termina con éxito (el mensaje se confirma)")
    void duplicadoTerminaBien() {
        when(caso.registrar(any())).thenReturn(Resultado.DUPLICADA);

        listener.recibir(mensaje(sobre("pago.aplicado", PAGO)));

        verify(caso).registrar(any());
    }

    @Test
    @DisplayName("datos inválidos de un tipo conocido lanzan excepción (los reintentos y la DLQ la manejan)")
    void datosInvalidos() {
        String[] invalidos = {
                "esto no es json",
                "[]",
                "{}",
                // eventoId que no es UUID
                sobre("pago.aplicado", PAGO).replace(EVENTO, "no-es-uuid"),
                // ocurridoEn que no es una fecha
                sobre("pago.aplicado", PAGO).replace("2026-12-17T10:00:00Z", "ayer"),
                // sin datos
                "{\"eventoId\":\"" + EVENTO + "\",\"tipo\":\"pago.aplicado\",\"ocurridoEn\":\"2026-12-17T10:00:00Z\"}",
                // sin tipo
                "{\"eventoId\":\"" + EVENTO + "\",\"ocurridoEn\":\"2026-12-17T10:00:00Z\",\"datos\":" + PAGO + "}",
                // clienteId ausente, en blanco y de 21 caracteres
                sobre("pago.aplicado", PAGO.replace("\"clienteId\":\"CLI-001\",", "")),
                sobre("pago.aplicado", PAGO.replace("CLI-001", "   ")),
                sobre("pago.aplicado", PAGO.replace("CLI-001", "C".repeat(21))),
                // monto que no es número, valor cero, cuota que no es entera ni positiva
                sobre("credito.desembolsado", DESEMBOLSADO.replace("10000000.00", "\"mucho\"")),
                sobre("credito.desembolsado", DESEMBOLSADO.replace("10000000.00", "0")),
                sobre("pago.aplicado", PAGO.replace("\"numeroCuota\":3", "\"numeroCuota\":3.5")),
                sobre("pago.aplicado", PAGO.replace("\"numeroCuota\":3", "\"numeroCuota\":0")),
                // campos requeridos que faltan
                sobre("pago.aplicado", PAGO.replace("\"saldoPendiente\":6000000.00", "\"x\":1")),
                sobre("solicitud.aprobada", APROBADA.replace("\"plazoMeses\":12,", "")),
                sobre("solicitud.aprobada", APROBADA.replace("\"tasaEfectivaAnual\":24.50,", "")),
                sobre("solicitud.rechazada", RECHAZADA.replace("\"motivo\":\"Ingresos insuficientes\"", "\"motivo\":\"  \"")),
                sobre("solicitud.rechazada", RECHAZADA.replace("Ingresos insuficientes", "m".repeat(501))),
                sobre("credito.desembolsado", DESEMBOLSADO.replace("\"creditoId\":\"c-1\",", ""))
        };
        for (String cuerpo : invalidos) {
            assertThatThrownBy(() -> listener.recibir(mensaje(cuerpo)))
                    .as(cuerpo)
                    .isInstanceOf(RuntimeException.class);
        }
        verifyNoInteractions(caso);
    }
}
