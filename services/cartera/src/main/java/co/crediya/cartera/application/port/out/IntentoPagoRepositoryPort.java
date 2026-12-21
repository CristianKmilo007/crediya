package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Puerto de salida: guardar y consultar intentos de pago en línea. La aplicación define qué necesita; la
 * infraestructura decide cómo (aquí JPA y PostgreSQL).
 */
public interface IntentoPagoRepositoryPort {

    /**
     * Inserta o actualiza el intento. El cambio se escribe en la base de datos en esta llamada y no al final de la
     * transacción.
     *
     * @throws co.crediya.cartera.domain.ConflictoDeEstadoException con el código {@code PAGO_EN_CURSO} si el guardado
     *         crearía un segundo intento PENDIENTE para la misma cuota del mismo crédito
     */
    void guardar(IntentoPago intento);

    Optional<IntentoPago> buscarPorId(IntentoPagoId id);

    /**
     * Igual que {@link #buscarPorId}, pero bloquea la fila hasta que termine la transacción en curso, de modo que dos
     * confirmaciones simultáneas del mismo intento se ejecuten una después de la otra. <b>Debe llamarse dentro de una
     * transacción</b>; sin ella el bloqueo se libera al instante y no protege nada.
     */
    Optional<IntentoPago> buscarPorIdParaActualizar(IntentoPagoId id);

    /** El intento PENDIENTE de esa cuota, si lo hay (a lo sumo uno, por la regla de unicidad). */
    Optional<IntentoPago> buscarPendiente(CreditoId creditoId, int numeroCuota);

    /**
     * Intentos PENDIENTES que ya tienen cobro en la pasarela (identificador de transacción) y se crearon en el
     * intervalo {@code [creadosDesde, creadosHasta)}, del más antiguo al más reciente y con un máximo de
     * {@code limite}. Lo usa el reconciliador para confirmar los pagos a los que el cliente no volvió.
     */
    List<IntentoPago> buscarPendientesConCobro(Instant creadosDesde, Instant creadosHasta, int limite);
}
