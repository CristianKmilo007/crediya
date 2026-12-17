package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso: listar los créditos de un cliente. Solo lee, por eso la transacción es de solo lectura. */
public class ListarMisCreditosService implements ListarMisCreditosUseCase {

    private final CreditoRepositoryPort repositorio;

    public ListarMisCreditosService(CreditoRepositoryPort repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Credito> listar(ClienteId clienteId) {
        return repositorio.buscarPorCliente(clienteId);
    }
}
