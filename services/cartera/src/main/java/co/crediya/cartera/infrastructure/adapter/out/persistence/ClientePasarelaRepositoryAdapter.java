package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: implementa {@link ClientePasarelaRepositoryPort} con JPA.
 *
 * <p>No es transaccional a propósito: cada llamada al repositorio es su propia transacción corta.
 */
@Component
class ClientePasarelaRepositoryAdapter implements ClientePasarelaRepositoryPort {

    private final ClientePasarelaJpaRepository clientes;

    ClientePasarelaRepositoryAdapter(ClientePasarelaJpaRepository clientes) {
        this.clientes = clientes;
    }

    @Override
    public Optional<String> buscar(ClienteId clienteId, String pasarela) {
        return clientes.findById(new ClientePasarelaEntity.Clave(clienteId.valor(), pasarela))
                .map(fila -> fila.clientePasarelaId);
    }

    /**
     * Inserta la fila si el cliente todavía no tiene cuenta en esa pasarela. Si otra petición ya la registró (la clave
     * primaria decide cuál gana), se relee y se devuelve el identificador que quedó guardado. Una violación de otra
     * restricción (la cuenta de la pasarela ya pertenece a otro cliente) se propaga sin cambios.
     */
    @Override
    public String registrar(ClienteId clienteId, String pasarela, String clientePasarelaId, Instant creadoEn) {
        int insertadas = clientes.insertarSiAusente(clienteId.valor(), pasarela, clientePasarelaId, creadoEn);
        if (insertadas == 1) {
            return clientePasarelaId;
        }
        return buscar(clienteId, pasarela).orElseThrow(() -> new IllegalStateException(
                "No se pudo registrar al cliente en la pasarela ni releer el registro existente"));
    }
}
