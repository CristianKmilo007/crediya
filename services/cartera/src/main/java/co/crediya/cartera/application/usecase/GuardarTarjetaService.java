package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Tarjeta;
import java.time.Clock;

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

    private final ClientesDePasarela clientes;
    private final TarjetasPasarelaPort pasarela;

    public GuardarTarjetaService(ClientePasarelaRepositoryPort clientes, TarjetasPasarelaPort pasarela, Clock reloj) {
        this.clientes = new ClientesDePasarela(clientes, pasarela, reloj);
        this.pasarela = pasarela;
    }

    @Override
    public Tarjeta guardar(ClienteId clienteId, String nombreCliente, String tokenId, String deviceSessionId) {
        String clientePasarelaId = clientes.asegurar(clienteId, nombreCliente);
        return pasarela.guardarTarjeta(clientePasarelaId, tokenId, deviceSessionId);
    }
}
