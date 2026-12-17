package co.crediya.notificaciones.infrastructure.adapter.out.sms;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.crediya.notificaciones.domain.ClienteId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** El SMS simulado escribe exactamente una línea INFO por mensaje. */
class EnviadorSmsLogAdapterTest {

    @Test
    @DisplayName("un SMS simulado = una línea INFO con el cliente y el texto")
    void unaLineaPorSms() {
        Logger logger = (Logger) LoggerFactory.getLogger(EnviadorSmsLogAdapter.class);
        ListAppender<ILoggingEvent> registro = new ListAppender<>();
        registro.start();
        logger.addAppender(registro);
        try {
            new EnviadorSmsLogAdapter().enviar(new ClienteId("CLI-001"), "Su crédito por $1.000.000,00 fue desembolsado.");
        } finally {
            logger.detachAppender(registro);
        }

        assertThat(registro.list).hasSize(1);
        assertThat(registro.list.get(0).getLevel()).isEqualTo(Level.INFO);
        assertThat(registro.list.get(0).getFormattedMessage())
                .isEqualTo("SMS simulado para el cliente CLI-001: Su crédito por $1.000.000,00 fue desembolsado.");
    }
}
