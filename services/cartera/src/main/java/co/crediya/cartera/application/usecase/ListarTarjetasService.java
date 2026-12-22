package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.ListarTarjetasUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Tarjeta;
import java.time.Clock;
import java.util.List;

/**
 * Caso de uso: listar las tarjetas del cliente. Se leen de la pasarela cada vez, así que no hay una segunda copia que
 * mantener al día. Un cliente que esta base de datos no conoce se busca en la pasarela, porque puede tener tarjetas allí;
 * si tampoco existe, se responde una lista vacía.
 *
 * <p>No es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una transacción.
 */
public class ListarTarjetasService implements ListarTarjetasUseCase {

    private final ClientesDePasarela clientes;
    private final TarjetasPasarelaPort pasarela;

    public ListarTarjetasService(ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela, Clock reloj) {
        this.clientes = new ClientesDePasarela(clientes, pasarela, reloj);
        this.pasarela = pasarela;
    }

    @Override
    public List<Tarjeta> listar(ClienteId clienteId) {
        return clientes.encontrar(clienteId).map(pasarela::listarTarjetas).orElse(List.of());
    }
}
