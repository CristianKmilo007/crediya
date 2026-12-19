package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import java.util.List;

/** Puerto de entrada: un cliente consulta sus créditos, el más reciente primero. */
public interface ListarMisCreditosUseCase {

    List<Credito> listar(ClienteId clienteId);
}
