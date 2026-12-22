package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import java.time.Instant;
import java.util.Optional;

/**
 * Puerto de salida: el identificador que la pasarela de pagos le dio a cada cliente de CrediYa (en Openpay, el
 * {@code customer}). Se crea una vez, la primera vez que el cliente guarda una tarjeta, y se reutiliza siempre.
 */
public interface ClientePasarelaRepositoryPort {

    /** El identificador del cliente en esa pasarela, si ya se creó. */
    Optional<String> buscar(ClienteId clienteId, String pasarela);

    /**
     * Registra el identificador del cliente en la pasarela y devuelve el que quedó guardado. Si dos peticiones guardan
     * a la vez, la restricción de unicidad de la base de datos decide cuál gana y la perdedora devuelve el ganador.
     */
    String registrar(ClienteId clienteId, String pasarela, String clientePasarelaId, Instant creadoEn);
}
