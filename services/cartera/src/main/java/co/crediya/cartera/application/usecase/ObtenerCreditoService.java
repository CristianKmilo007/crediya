package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: obtener un crédito propio con su calendario. Un crédito ajeno se trata igual que uno inexistente
 * (404): así no se revela que el crédito de otra persona existe.
 */
public class ObtenerCreditoService implements ObtenerCreditoUseCase {

    private final CreditoRepositoryPort repositorio;

    public ObtenerCreditoService(CreditoRepositoryPort repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(readOnly = true)
    public Credito obtener(CreditoId id, ClienteId clienteId) {
        return repositorio.buscarPorId(id)
                .filter(credito -> credito.clienteId().equals(clienteId))
                .orElseThrow(() -> RecursoNoEncontradoException.credito(id));
    }
}
