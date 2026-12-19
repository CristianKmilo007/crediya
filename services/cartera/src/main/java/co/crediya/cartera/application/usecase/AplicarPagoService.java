package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.PagarCuotaUseCase.PagoRealizado;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;

/**
 * La parte transaccional del pago: cargar el crédito, aplicar el pago en el dominio, guardar y dejar el evento
 * {@code pago.aplicado} en la bandeja de salida, todo en una transacción.
 *
 * <p>Es una clase aparte de {@link PagarCuotaService} a propósito. La llave de idempotencia (Redis) debe liberarse
 * si el pago falla EN CUALQUIER punto, incluido el momento de confirmar la transacción (commit), que ocurre cuando
 * el método {@code @Transactional} ya terminó. Si la reserva de la llave estuviera dentro del mismo método
 * transaccional, un fallo en el commit dejaría la llave reservada sin que nadie pudiera liberarla. Con dos clases,
 * {@code PagarCuotaService} (sin transacción) llama a este método, la transacción se confirma al volver, y recién
 * entonces puede decidir si libera la llave. (En Spring, llamar a un método {@code @Transactional} de la misma
 * clase no abre transacción, así que no bastaba con dos métodos.)
 */
public class AplicarPagoService {

    private final CreditoRepositoryPort repositorio;
    private final PublicadorEventosPort publicador;
    private final Clock reloj;

    public AplicarPagoService(CreditoRepositoryPort repositorio, PublicadorEventosPort publicador, Clock reloj) {
        this.repositorio = repositorio;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    /**
     * Aplica el pago de una cuota en una sola transacción: carga el crédito del cliente, ejecuta
     * {@link Credito#aplicarPago} (que valida las reglas), guarda el resultado y deja {@code pago.aplicado} en la
     * bandeja de salida. Si cualquier paso falla, la transacción se deshace completa (crédito, movimiento y evento).
     *
     * @param id           crédito a pagar
     * @param clienteId    cliente autenticado; un crédito de otro cliente responde como inexistente
     * @param numeroCuota  número de la cuota, que debe ser la siguiente pendiente
     * @return el resultado del pago, con el saldo y el estado del crédito después de pagar
     * @throws RecursoNoEncontradoException si el crédito no existe, es de otro cliente o la cuota no existe
     * @throws org.springframework.dao.OptimisticLockingFailureException si otro pago modificó el crédito al mismo tiempo
     */
    @Transactional
    public PagoRealizado aplicar(CreditoId id, ClienteId clienteId, int numeroCuota) {
        Credito credito = repositorio.buscarPorId(id)
                .filter(c -> c.clienteId().equals(clienteId))
                .orElseThrow(() -> RecursoNoEncontradoException.credito(id));
        Instant ahora = reloj.instant();
        credito.aplicarPago(numeroCuota, ahora);
        // "guardar" escribe en la base de datos al instante (flush), de modo que un conflicto de concurrencia
        // (otro pago simultáneo del mismo crédito) se detecta aquí y no al confirmar la transacción.
        repositorio.guardar(credito);
        publicador.publicar(credito.extraerEventos());
        return new PagoRealizado(credito.id(), numeroCuota, credito.cuotas().get(numeroCuota - 1).valor(),
                credito.saldoPendiente(), credito.estado(), ahora);
    }
}
