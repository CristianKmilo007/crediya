package co.crediya.cartera.infrastructure.adapter.out.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.crediya.cartera.domain.ClienteId;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * Pruebas unitarias del adaptador de idempotencia con un {@link StringRedisTemplate} simulado (sin Redis real): el
 * nombre de la clave incluye al cliente y, cuando Redis no responde, el adaptador falla abierto y deja una advertencia.
 * Con Redis real se prueba en {@code PagoHttpIT} (nombre, vigencia y aislamiento entre clientes).
 */
@ExtendWith(MockitoExtension.class)
class IdempotenciaPagoRedisAdapterTest {

    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    @Mock
    StringRedisTemplate redis;
    @Mock
    ValueOperations<String, String> valores;

    private final ListAppender<ILoggingEvent> registro = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(IdempotenciaPagoRedisAdapter.class);

    @BeforeEach
    void capturarRegistro() {
        registro.start();
        logger.addAppender(registro);
    }

    @AfterEach
    void soltarRegistro() {
        logger.detachAppender(registro);
    }

    @Test
    @DisplayName("la clave incluye al cliente: idem:pago:<clienteId>:<llave>, con SET NX y vigencia de 24 horas")
    void clavePorCliente() {
        when(redis.opsForValue()).thenReturn(valores);
        when(valores.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        boolean reservada = new IdempotenciaPagoRedisAdapter(redis).reservar(CLIENTE, "pago-1");

        assertThat(reservada).isTrue();
        verify(valores).setIfAbsent(eq("idem:pago:CLI-001:pago-1"), anyString(), eq(Duration.ofHours(24)));
    }

    @Test
    @DisplayName("una llave que ya existe no se reserva de nuevo (SET NX devuelve false)")
    void llaveYaReservada() {
        when(redis.opsForValue()).thenReturn(valores);
        when(valores.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        assertThat(new IdempotenciaPagoRedisAdapter(redis).reservar(CLIENTE, "pago-1")).isFalse();
    }

    @Test
    @DisplayName("liberar borra la clave del cliente")
    void liberaLaClaveDelCliente() {
        new IdempotenciaPagoRedisAdapter(redis).liberar(CLIENTE, "pago-1");

        verify(redis).delete("idem:pago:CLI-001:pago-1");
    }

    @Test
    @DisplayName("Redis caído: reservar falla abierta (true, el pago continúa) y deja una advertencia")
    void redisCaidoFallaAbierta() {
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("conexión rechazada"));

        boolean reservada = new IdempotenciaPagoRedisAdapter(redis).reservar(CLIENTE, "pago-1");

        assertThat(reservada).isTrue();
        assertThat(registro.list).singleElement().satisfies(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("Redis no disponible");
        });
    }

    @Test
    @DisplayName("Redis caído: liberar no lanza ni oculta el error del pago; solo advierte")
    void redisCaidoAlLiberar() {
        when(redis.delete(anyString())).thenThrow(new RedisConnectionFailureException("conexión rechazada"));

        new IdempotenciaPagoRedisAdapter(redis).liberar(CLIENTE, "pago-1");

        assertThat(registro.list).singleElement().satisfies(evento ->
                assertThat(evento.getLevel()).isEqualTo(Level.WARN));
    }
}
