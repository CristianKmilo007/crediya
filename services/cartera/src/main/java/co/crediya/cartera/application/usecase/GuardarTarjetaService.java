package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Tarjeta;
import java.time.Clock;
import java.util.Optional;

/**
 * Caso de uso: guardar una tarjeta. Se asegura de que el cliente exista en la pasarela (lo crea la primera vez) y le
 * guarda la tarjeta que corresponde al token.
 *
 * <p>Esta clase NO es transaccional, a propósito: las llamadas HTTP a la pasarela no deben ocurrir dentro de una
 * transacción de base de datos. Cada operación del repositorio es su propia transacción corta. Igual que en
 * {@link IniciarPagoEnLineaService}, el estado queda consistente entre una llamada y otra: si la pasarela falla después
 * de crear al cliente, el cliente queda registrado y el siguiente intento lo reutiliza.
 */
public class GuardarTarjetaService implements GuardarTarjetaUseCase {

    /** Máximo de tarjetas guardadas por cliente; es también lo que la pasarela entrega al listarlas ({@code limit=10}). */
    public static final int MAX_TARJETAS = 10;
    /** Mensaje del 409 cuando el cliente ya tiene el máximo de tarjetas. */
    public static final String MENSAJE_LIMITE = "Ya tiene 10 tarjetas guardadas. Borre una para guardar otra.";

    private final ClientesDePasarela clientes;
    private final TarjetasPasarelaPort pasarela;

    public GuardarTarjetaService(ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela, Clock reloj) {
        this.clientes = new ClientesDePasarela(clientes, pasarela, reloj);
        this.pasarela = pasarela;
    }

    @Override
    public Tarjeta guardar(ClienteId clienteId, String nombreCliente, String tokenId, String deviceSessionId) {
        // Un cliente que todavía no existe en la pasarela no tiene tarjetas: no se la llama solo para contarlas.
        // La comprobación no es atómica: dos guardados simultáneos pueden pasar los dos con 9 tarjetas y dejar 11. Es un
        // límite de comodidad (la lista solo muestra 10), no de seguridad, así que no se bloquea nada para evitarlo.
        Optional<String> existente = clientes.buscar(clienteId);
        if (existente.isPresent() && pasarela.listarTarjetas(existente.get()).size() >= MAX_TARJETAS) {
            throw new ConflictoDeEstadoException(CodigoError.TARJETAS_LIMITE, MENSAJE_LIMITE);
        }
        String clientePasarelaId = existente.orElseGet(() -> clientes.asegurar(clienteId, nombreCliente));
        return pasarela.guardarTarjeta(clientePasarelaId, tokenId, deviceSessionId);
    }
}
