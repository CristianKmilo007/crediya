package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.infrastructure.config.SimulacionProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.json.JsonMapper;

/**
 * Límite de peticiones por IP para la simulación pública, con un contador en Redis.
 *
 * <p>La simulación no pide autenticación, así que cualquiera podría llamarla en un ciclo. Cada petición
 * incrementa con {@code INCR} el contador de su ventana, la clave {@code rl:simulacion:<ip>:<minuto>}, donde
 * el minuto es el tiempo Unix dividido entre 60; la primera vez se le pone {@code EXPIRE} de 60 s para que
 * Redis lo borre solo. Si el contador supera el límite configurado, se responde 429 con {@code Retry-After}
 * (segundos hasta el siguiente minuto). Es un "contador de ventana fija": simple, y suficiente para proteger.
 *
 * <p>Es un {@link HandlerInterceptor}: código que corre antes del controlador, como un {@code Guard} o un
 * middleware de NestJS. Vive en infraestructura porque limitar peticiones es una preocupación de HTTP, no del negocio.
 *
 * <p><b>Falla abierta (fail open):</b> si Redis no responde, se registra una advertencia y la petición pasa.
 * Es preferible perder temporalmente el límite que dejar sin servicio la simulación por una dependencia auxiliar.
 *
 * <p><b>La IP:</b> se usa {@link HttpServletRequest#getRemoteAddr()}, la dirección de la conexión TCP. No se
 * confía en el encabezado {@code X-Forwarded-For}: cualquier cliente puede enviarlo con el valor que quiera,
 * así que un atacante cambiaría de "IP" en cada petición y evitaría el límite. Solo sería correcto leerlo detrás de
 * un proxy de confianza que lo sobrescriba (en ese caso se configura Spring con {@code server.forward-headers-strategy}
 * y la lista de proxies confiables, de modo que {@code getRemoteAddr()} ya devuelva la IP real del cliente).
 */
public class LimiteSimulacionInterceptor implements HandlerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(LimiteSimulacionInterceptor.class);
    private static final Duration VIDA_DE_LA_VENTANA = Duration.ofSeconds(60);

    private final StringRedisTemplate redis;
    private final SimulacionProperties propiedades;
    private final Clock reloj;
    private final JsonMapper json;

    public LimiteSimulacionInterceptor(StringRedisTemplate redis, SimulacionProperties propiedades, Clock reloj,
                                       JsonMapper json) {
        this.redis = redis;
        this.propiedades = propiedades;
        this.reloj = reloj;
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        int limite = propiedades.limitePorMinuto();
        if (limite <= 0) {
            return true; // 0 = límite desactivado (la prueba de carga con JMeter lo apaga).
        }
        long segundos = reloj.instant().getEpochSecond();
        String clave = "rl:simulacion:" + request.getRemoteAddr() + ":" + (segundos / 60);
        try {
            Long contador = redis.opsForValue().increment(clave);
            if (contador != null && contador == 1) {
                redis.expire(clave, VIDA_DE_LA_VENTANA);
            }
            if (contador != null && contador > limite) {
                rechazar(response, 60 - (segundos % 60));
                return false;
            }
        } catch (RuntimeException e) {
            LOG.warn("Redis no disponible: se omite el límite de peticiones de la simulación ({})", e.toString());
        }
        return true;
    }

    private void rechazar(HttpServletResponse response, long segundosParaReintentar) throws java.io.IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(segundosParaReintentar));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), ErrorRespuesta.de("LIMITE_EXCEDIDO",
                "Demasiadas simulaciones desde esta dirección. Intente de nuevo en " + segundosParaReintentar + " segundos"));
    }
}
