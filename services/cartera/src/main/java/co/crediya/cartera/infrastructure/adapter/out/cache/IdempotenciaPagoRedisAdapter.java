package co.crediya.cartera.infrastructure.adapter.out.cache;

import co.crediya.cartera.application.port.out.IdempotenciaPagoPort;
import co.crediya.cartera.domain.ClienteId;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: llaves de idempotencia de pagos en Redis.
 *
 * <p>Clave: {@code idem:pago:<clienteId>:<Idempotency-Key>}. {@code SET key valor NX EX 86400} (en Spring,
 * {@code setIfAbsent(clave, valor, ttl)}) es atómico: de dos peticiones simultáneas con la misma llave, Redis deja
 * escribir solo a una. Es un candado con caducidad automática (24 horas), sin tabla ni limpieza.
 *
 * <h3>Por qué la clave incluye al cliente</h3>
 * Si la clave fuera solo la llave, otro cliente que enviara la misma (por ejemplo "pago-1") recibiría un 409 falso
 * mientras la llave siguiera reservada, y además podría descubrir qué llaves usan los demás sondeando respuestas.
 * Con el cliente dentro de la clave, cada uno tiene su propio espacio de llaves. El identificador del cliente sale del
 * token ya validado (nunca del cuerpo de la petición) y tiene el formato {@code CLI-001}, sin {@code ':'}, así que
 * la unión {@code cliente:llave} no puede confundirse con la de otro cliente.
 *
 * <h3>Falla abierta (fail open)</h3>
 * Si Redis no responde, se registra una advertencia y el pago continúa: {@link #reservar} devuelve {@code true}.
 * Motivo: esta llave es una protección ADICIONAL contra el doble clic. La garantía de fondo vive en el dominio y la
 * base de datos: una cuota ya pagada responde 409 y una cuota fuera de orden 422, y dos pagos simultáneos del mismo
 * crédito chocan en el bloqueo optimista. Por eso, con Redis caído, un reintento no puede cobrar dos veces la misma
 * cuota; lo peor que ocurre es que el cliente reciba CUOTA_YA_PAGADA en lugar de PAGO_DUPLICADO. Rechazar todos los
 * pagos por una dependencia auxiliar sería peor.
 */
@Component
class IdempotenciaPagoRedisAdapter implements IdempotenciaPagoPort {

    private static final Logger LOG = LoggerFactory.getLogger(IdempotenciaPagoRedisAdapter.class);
    private static final String PREFIJO = "idem:pago:";
    private static final Duration VIGENCIA = Duration.ofHours(24);

    private final StringRedisTemplate redis;

    IdempotenciaPagoRedisAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Nombre de la clave en Redis: {@code idem:pago:<clienteId>:<llave>}. */
    static String clave(ClienteId clienteId, String llave) {
        return PREFIJO + clienteId.valor() + ":" + llave;
    }

    @Override
    public boolean reservar(ClienteId clienteId, String llave) {
        try {
            return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(clave(clienteId, llave), "1", VIGENCIA));
        } catch (RuntimeException e) {
            LOG.warn("Redis no disponible: el pago continúa sin llave de idempotencia ({})", e.toString());
            return true;
        }
    }

    @Override
    public void liberar(ClienteId clienteId, String llave) {
        try {
            redis.delete(clave(clienteId, llave));
        } catch (RuntimeException e) {
            // La llave caducará sola a las 24 horas; no se oculta el error original del pago por esto.
            LOG.warn("No se pudo liberar la llave de idempotencia (caducará sola): {}", e.toString());
        }
    }
}
