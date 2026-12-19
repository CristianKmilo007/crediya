package co.crediya.notificaciones.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase.Resultado;
import co.crediya.notificaciones.application.port.out.EnviadorSms;
import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Dinero;
import co.crediya.notificaciones.domain.Notificacion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;

/**
 * Pruebas de los casos de uso con los puertos de salida simulados (Mockito): sin base de datos ni RabbitMQ.
 * Verifican la regla central del servicio: el SMS se envía como máximo una vez y solo después de guardar.
 */
class CasosDeUsoTest {

    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    private final NotificacionRepositoryPort repositorio = mock(NotificacionRepositoryPort.class);
    private final EnviadorSms sms = mock(EnviadorSms.class);
    private final RegistrarNotificacionService registrar = new RegistrarNotificacionService(repositorio, sms);

    private final Logger loggerDelCaso = (Logger) LoggerFactory.getLogger(RegistrarNotificacionService.class);
    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();

    @BeforeEach
    void capturarRegistro() {
        registro.start();
        loggerDelCaso.addAppender(registro);
    }

    @AfterEach
    void soltarRegistro() {
        loggerDelCaso.detachAppender(registro);
    }

    private static Notificacion notificacion() {
        return Notificacion.creditoDesembolsado(UUID.randomUUID(), Instant.parse("2026-12-17T10:00:00Z"), CLIENTE,
                new Dinero(new BigDecimal("1000000")));
    }

    @Test
    @DisplayName("un evento nuevo guarda la notificación y envía exactamente un SMS, después de guardar")
    void eventoNuevo() {
        Notificacion n = notificacion();
        when(repositorio.guardarSiNueva(n)).thenReturn(true);

        Resultado resultado = registrar.registrar(n);

        assertThat(resultado).isEqualTo(Resultado.REGISTRADA);
        InOrder orden = inOrder(repositorio, sms);
        orden.verify(repositorio).guardarSiNueva(n);
        orden.verify(sms).enviar(CLIENTE, n.mensaje());
        orden.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("un evento duplicado no envía ningún SMS")
    void eventoDuplicado() {
        Notificacion n = notificacion();
        when(repositorio.guardarSiNueva(n)).thenReturn(false);

        Resultado resultado = registrar.registrar(n);

        assertThat(resultado).isEqualTo(Resultado.DUPLICADA);
        verifyNoInteractions(sms);
    }

    @Test
    @DisplayName("si el SMS falla, se registra una advertencia y no se relanza la excepción")
    void falloDelSms() {
        Notificacion n = notificacion();
        when(repositorio.guardarSiNueva(n)).thenReturn(true);
        doThrow(new IllegalStateException("proveedor caído")).when(sms).enviar(any(), any());

        Resultado resultado = registrar.registrar(n);

        assertThat(resultado).isEqualTo(Resultado.REGISTRADA);
        verify(sms).enviar(CLIENTE, n.mensaje());
        assertThat(registro.list).hasSize(1);
        ILoggingEvent advertencia = registro.list.get(0);
        assertThat(advertencia.getLevel()).isEqualTo(Level.WARN);
        assertThat(advertencia.getFormattedMessage()).contains(n.id().toString()).contains(n.eventoId().toString());
        assertThat(advertencia.getThrowableProxy().getMessage()).isEqualTo("proveedor caído");
    }

    @Test
    @DisplayName("si guardar falla, la excepción sale (RabbitMQ reintenta) y no se envía ningún SMS")
    void falloAlGuardar() {
        Notificacion n = notificacion();
        when(repositorio.guardarSiNueva(n)).thenThrow(new IllegalStateException("base de datos caída"));

        assertThatThrownBy(() -> registrar.registrar(n)).isInstanceOf(IllegalStateException.class);

        verify(sms, never()).enviar(any(), any());
    }

    @Test
    @DisplayName("la consulta pide como máximo 100 notificaciones del cliente al repositorio")
    void listar() {
        Notificacion n = notificacion();
        when(repositorio.masRecientesDe(CLIENTE, 100)).thenReturn(List.of(n));

        List<Notificacion> mias = new ListarMisNotificacionesService(repositorio).listar(CLIENTE);

        assertThat(mias).containsExactly(n);
    }
}
