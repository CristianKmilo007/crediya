package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.EliminarTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import java.time.Clock;

/**
 * Caso de uso: borrar una tarjeta del cliente. La operación siempre pasa por la cuenta del propio cliente en la
 * pasarela, así que nadie puede borrar la tarjeta de otro. Un cliente sin registro todavía no vio ninguna tarjeta (la
 * lista lo registra antes de mostrarlas): se responde 404 sin llamar a la pasarela.
 *
 * <p>No es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una transacción.
 */
public class EliminarTarjetaService implements EliminarTarjetaUseCase {

    /** Mensaje del 404; es el mismo cuando la tarjeta no existe y cuando es de otro cliente. */
    public static final String MENSAJE_NO_ENCONTRADA = "No se encontró la tarjeta.";

    private final ClientesDePasarela clientes;
    private final TarjetasPasarelaPort pasarela;

    public EliminarTarjetaService(ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela, Clock reloj) {
        this.clientes = new ClientesDePasarela(clientes, pasarela, reloj);
        this.pasarela = pasarela;
    }

    @Override
    public void eliminar(ClienteId clienteId, String tarjetaId) {
        String clientePasarelaId = clientes.buscar(clienteId)
                .orElseThrow(() -> new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA,
                        MENSAJE_NO_ENCONTRADA));
        pasarela.eliminarTarjeta(clientePasarelaId, tarjetaId);
    }
}
