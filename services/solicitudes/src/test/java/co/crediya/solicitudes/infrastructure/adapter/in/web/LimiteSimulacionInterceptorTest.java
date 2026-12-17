package co.crediya.solicitudes.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.solicitudes.infrastructure.config.SimulacionProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** Pruebas unitarias del límite de peticiones: contador por IP y minuto, 429, y falla abierta si Redis cae. */
@ExtendWith(MockitoExtension.class)
class LimiteSimulacionInterceptorTest {

    /** 2026-12-17T10:00:20Z: epoch 1781690420 -> minuto 29694840, a 20 s del inicio de la ventana. */
    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:20Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final String CLAVE = "rl:simulacion:10.1.2.3:" + (AHORA.getEpochSecond() / 60);

    @Mock
    StringRedisTemplate redis;
    @Mock
    ValueOperations<String, String> operaciones;

    MockHttpServletRequest peticion = new MockHttpServletRequest("GET", "/api/simulaciones");
    MockHttpServletResponse respuesta = new MockHttpServletResponse();

    @BeforeEach
    void preparar() {
        peticion.setRemoteAddr("10.1.2.3");
    }

    private LimiteSimulacionInterceptor interceptor(int limite) {
        return new LimiteSimulacionInterceptor(redis, new SimulacionProperties(limite), RELOJ, JsonMapper.builder().build());
    }

    @Test
    @DisplayName("la primera petición de la ventana pasa y programa la expiración de la clave")
    void primeraPeticion() throws Exception {
        when(redis.opsForValue()).thenReturn(operaciones);
        when(operaciones.increment(CLAVE)).thenReturn(1L);

        assertThat(interceptor(3).preHandle(peticion, respuesta, new Object())).isTrue();

        verify(redis).expire(CLAVE, Duration.ofSeconds(60));
        assertThat(respuesta.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("la petición que iguala el límite todavía pasa y no reinicia la expiración")
    void enElLimite() throws Exception {
        when(redis.opsForValue()).thenReturn(operaciones);
        when(operaciones.increment(CLAVE)).thenReturn(3L);

        assertThat(interceptor(3).preHandle(peticion, respuesta, new Object())).isTrue();

        verify(redis, never()).expire(anyString(), org.mockito.ArgumentMatchers.any(Duration.class));
    }

    @Test
    @DisplayName("429 LIMITE_EXCEDIDO con Retry-After cuando se supera el límite")
    void superaElLimite() throws Exception {
        when(redis.opsForValue()).thenReturn(operaciones);
        when(operaciones.increment(CLAVE)).thenReturn(4L);

        assertThat(interceptor(3).preHandle(peticion, respuesta, new Object())).isFalse();

        assertThat(respuesta.getStatus()).isEqualTo(429);
        assertThat(respuesta.getHeader("Retry-After")).isEqualTo("40"); // faltan 40 s para el siguiente minuto
        assertThat(respuesta.getContentType()).startsWith("application/json");
        assertThat(respuesta.getContentAsString())
                .contains("\"codigo\":\"LIMITE_EXCEDIDO\"", "\"mensaje\":", "\"detalles\":[]");
    }

    @Test
    @DisplayName("usa la IP de la conexión y no el encabezado X-Forwarded-For, que cualquiera puede falsificar")
    void ignoraXForwardedFor() throws Exception {
        peticion.addHeader("X-Forwarded-For", "6.6.6.6");
        when(redis.opsForValue()).thenReturn(operaciones);
        when(operaciones.increment(CLAVE)).thenReturn(1L);

        assertThat(interceptor(3).preHandle(peticion, respuesta, new Object())).isTrue();

        verify(operaciones).increment(CLAVE);
    }

    @Test
    @DisplayName("falla abierta: si Redis no responde, la petición pasa")
    void redisCaido() throws Exception {
        when(redis.opsForValue()).thenThrow(new QueryTimeoutException("Redis caído"));

        assertThat(interceptor(3).preHandle(peticion, respuesta, new Object())).isTrue();
        assertThat(respuesta.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("límite 0: desactivado, ni siquiera consulta Redis")
    void desactivado() throws Exception {
        assertThat(interceptor(0).preHandle(peticion, respuesta, new Object())).isTrue();

        verifyNoInteractions(redis);
    }
}
