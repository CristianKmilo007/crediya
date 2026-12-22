package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import java.time.Clock;
import java.util.Optional;

/**
 * Obtiene el identificador que la pasarela le dio a un cliente de CrediYa (su {@code customer} en Openpay). Lo comparten
 * los casos de uso de tarjetas.
 *
 * <p>No es transaccional, a propósito: la llamada HTTP a la pasarela no debe ocurrir dentro de una transacción de base
 * de datos. Cada operación del repositorio es su propia transacción corta.
 */
class ClientesDePasarela {

    private final ClientePasarelaRepositoryPort clientes;
    private final TarjetasPasarelaPort pasarela;
    private final Clock reloj;

    ClientesDePasarela(ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela, Clock reloj) {
        this.clientes = clientes;
        this.pasarela = pasarela;
        this.reloj = reloj;
    }

    /** El cliente en la pasarela, si ya se creó; no llama a la pasarela. */
    Optional<String> buscar(ClienteId clienteId) {
        return clientes.buscar(clienteId, pasarela.nombre());
    }

    /**
     * El cliente en la pasarela; si esta base de datos no lo conoce, lo busca allí y lo registra. Pasa cuando otra
     * instalación de CrediYa usa la misma cuenta de la pasarela, o cuando la base de datos se creó de nuevo: el cliente y
     * sus tarjetas siguen en la pasarela. Si no existe, no lo crea.
     */
    Optional<String> encontrar(ClienteId clienteId) {
        Optional<String> conocido = buscar(clienteId);
        if (conocido.isPresent()) {
            return conocido;
        }
        return pasarela.buscarCliente(clienteId)
                .map(encontrado -> clientes.registrar(clienteId, pasarela.nombre(), encontrado, reloj.instant()));
    }

    /**
     * El cliente en la pasarela, creándolo la primera vez. Si dos peticiones lo crean a la vez, la pasarela responde a la
     * segunda con el cliente que ya existe y la base de datos se queda con un solo registro (el repositorio devuelve el
     * que ganó).
     */
    String asegurar(ClienteId clienteId, String nombreCliente) {
        Optional<String> existente = buscar(clienteId);
        if (existente.isPresent()) {
            return existente.get();
        }
        String creado = pasarela.crearOBuscarCliente(clienteId, nombreCliente);
        return clientes.registrar(clienteId, pasarela.nombre(), creado, reloj.instant());
    }
}
