package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Tarjeta;
import java.time.Clock;
import java.util.List;

/**
 * Caso de uso: guardar una tarjeta. Se asegura de que el cliente exista en la pasarela (lo crea la primera vez) y le
 * guarda la tarjeta que corresponde al token. Una tarjeta que el cliente ya tenía no queda dos veces.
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
        String clientePasarelaId = clientes.asegurar(clienteId, nombreCliente);
        // Se listan también la primera vez: el cliente pudo guardar tarjetas desde otra instalación de CrediYa que use la
        // misma cuenta de la pasarela.
        // Ni el límite ni la tarjeta repetida se comprueban de forma atómica: dos guardados simultáneos pueden pasar los
        // dos. Son reglas de comodidad, no de seguridad, así que no se bloquea nada para evitarlo.
        List<Tarjeta> guardadas = pasarela.listarTarjetas(clientePasarelaId);
        if (guardadas.size() >= MAX_TARJETAS) {
            throw new ConflictoDeEstadoException(CodigoError.TARJETAS_LIMITE, MENSAJE_LIMITE);
        }
        Tarjeta nueva = pasarela.guardarTarjeta(clientePasarelaId, tokenId, deviceSessionId);
        // El token no dice qué tarjeta es, así que una repetida solo se reconoce después de guardarla: se borra la nueva
        // y se conserva la que ya estaba.
        if (guardadas.stream().anyMatch(nueva::repite)) {
            pasarela.eliminarTarjeta(clientePasarelaId, nueva.id());
            throw new ConflictoDeEstadoException(CodigoError.TARJETA_YA_GUARDADA,
                    TarjetasPasarelaPort.MENSAJE_YA_GUARDADA);
        }
        return nueva;
    }
}
