package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.application.port.out.IdempotenciaPagoPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;

/**
 * Caso de uso: pagar una cuota con llave de idempotencia.
 *
 * <p>Flujo:
 * <ol>
 *   <li>Reserva la llave del cliente ({@code SET NX} en Redis, con clave {@code <clienteId>:<llave>}). Si ese mismo
 *       cliente ya la había reservado, rechaza con 409 PAGO_DUPLICADO. Llaves iguales de clientes distintos no chocan.</li>
 *   <li>Aplica el pago en una transacción ({@link AplicarPagoService}).</li>
 *   <li>Si el pago falla por cualquier motivo (regla de negocio, conflicto de concurrencia, error al confirmar),
 *       libera la llave y relanza el error, para que el cliente pueda corregir y reintentar con la misma llave.</li>
 *   <li>Si el pago tiene éxito, la llave queda reservada 24 horas: repetir la petición da 409.</li>
 * </ol>
 *
 * <p>Esta clase NO es transaccional (ver {@link AplicarPagoService}). Es el mismo patrón que la cabecera
 * {@code Idempotency-Key} de las APIs de pagos como Stripe.
 */
public class PagarCuotaService implements PagarCuotaUseCase {

    private final IdempotenciaPagoPort idempotencia;
    private final AplicarPagoService aplicador;

    public PagarCuotaService(IdempotenciaPagoPort idempotencia, AplicarPagoService aplicador) {
        this.idempotencia = idempotencia;
        this.aplicador = aplicador;
    }

    @Override
    public PagoRealizado pagar(CreditoId id, ClienteId clienteId, int numeroCuota, String llaveIdempotencia) {
        // La llave se reserva por cliente: otro cliente que use el mismo texto no choca con esta reserva.
        if (!idempotencia.reservar(clienteId, llaveIdempotencia)) {
            throw new ConflictoDeEstadoException(CodigoError.PAGO_DUPLICADO,
                    "Ya se procesó una petición de pago con esta llave de idempotencia");
        }
        try {
            return aplicador.aplicar(id, clienteId, numeroCuota);
        } catch (RuntimeException | Error e) {
            idempotencia.liberar(clienteId, llaveIdempotencia);
            throw e;
        }
    }
}
