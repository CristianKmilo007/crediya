package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Prueba, con la aplicación completa y el proxy transaccional real de Spring, que la llave de idempotencia se libera
 * cuando el pago falla DESPUÉS de reservarla, y que el cliente puede reintentar con la misma llave.
 *
 * <p>Los fallos se provocan con {@link GanchosDePrueba}, que ejecuta una acción dentro de la transacción del pago, justo
 * antes de guardar el crédito. Son dos caminos distintos de fallo:
 * <ul>
 *   <li>un conflicto de concurrencia (otro proceso modificó el crédito): 409 CONFLICTO_CONCURRENCIA;</li>
 *   <li>un fallo al CONFIRMAR la transacción (commit), que ocurre cuando el método transaccional ya terminó y por eso
 *       la reserva de la llave vive en otra clase, fuera de la transacción (ver {@code AplicarPagoService}): 500.</li>
 * </ul>
 */
class LiberacionDeLlaveIT extends IntegracionBase {

    @Autowired
    StringRedisTemplate redis;

    private String clave(String cliente, String llave) {
        return "idem:pago:" + cliente + ":" + llave;
    }

    @Test
    @DisplayName("conflicto de concurrencia: 409 CONFLICTO_CONCURRENCIA, la llave se libera y la misma llave sirve después")
    void conflictoDeConcurrenciaLiberaLaLlave() throws Exception {
        String cliente = clienteUnico("CONF");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String llave = "llave-" + UUID.randomUUID();
        // Otro "proceso" cambia la versión del crédito después de que el pago lo leyó y antes de que lo guarde.
        GanchosDePrueba.antesDelProximoGuardado(
                () -> jdbc.update("UPDATE creditos SET version = version + 1 WHERE id = ?", creditoId));

        assertCodigo(pagar(creditoId, 1, token, llave), 409, "CONFLICTO_CONCURRENCIA");

        assertThat(redis.hasKey(clave(cliente, llave))).as("la llave debe quedar libre").isFalse();
        assertThat(estadoCuota(creditoId, 1)).isEqualTo("PENDIENTE");
        // Reintento con la MISMA llave: ya no hay conflicto ni llave reservada.
        Respuesta reintento = pagar(creditoId, 1, token, llave);
        assertThat(reintento.estado()).as(reintento.texto()).isEqualTo(200);
        assertThat(estadoCuota(creditoId, 1)).isEqualTo("PAGADA");
    }

    @Test
    @DisplayName("fallo al confirmar la transacción: 500, el pago se deshace, la llave se libera y la misma llave sirve después")
    void falloAlConfirmarLiberaLaLlave() throws Exception {
        String cliente = clienteUnico("COMMIT");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String llave = "llave-" + UUID.randomUUID();
        // Se registra una acción "antes de confirmar" que falla: el error ocurre en el commit, no dentro del método.
        GanchosDePrueba.antesDelProximoGuardado(() -> TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean soloLectura) {
                        throw new IllegalStateException("fallo simulado al confirmar");
                    }
                }));

        assertCodigo(pagar(creditoId, 1, token, llave), 500, "ERROR_INTERNO");

        assertThat(redis.hasKey(clave(cliente, llave))).as("la llave debe quedar libre").isFalse();
        // Todo se deshizo junto: ni cuota pagada, ni movimiento de pago, ni evento pago.aplicado en la bandeja.
        assertThat(estadoCuota(creditoId, 1)).isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos WHERE credito_id = ? AND tipo = 'PAGO'",
                Integer.class, creditoId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE tipo = 'pago.aplicado' AND datos LIKE ?",
                Integer.class, "%" + creditoId + "%")).isZero();
        Respuesta reintento = pagar(creditoId, 1, token, llave);
        assertThat(reintento.estado()).as(reintento.texto()).isEqualTo(200);
    }

    private String estadoCuota(UUID creditoId, int numero) {
        return jdbc.queryForObject("SELECT estado FROM cuotas WHERE credito_id = ? AND numero = ?", String.class,
                creditoId, numero);
    }
}
