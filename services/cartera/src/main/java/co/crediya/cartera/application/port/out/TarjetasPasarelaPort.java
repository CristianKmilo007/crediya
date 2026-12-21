package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Tarjeta;
import java.util.List;

/**
 * Puerto de salida: las tarjetas que los clientes guardan en la pasarela de pagos. La aplicación define qué necesita;
 * la infraestructura decide cómo (aquí, la API de Openpay).
 *
 * <p>Todas las operaciones sobre tarjetas reciben el identificador del cliente EN LA PASARELA (no el de CrediYa), de
 * modo que un cliente solo puede ver o borrar sus propias tarjetas. El número de la tarjeta nunca pasa por aquí: solo el
 * token que el navegador obtuvo directamente de la pasarela.
 *
 * <p>Los fallos de la pasarela se traducen a excepciones de negocio (tarjeta ya guardada, número inválido, vencida,
 * rechazada por el banco, token inválido, tarjeta inexistente) o a {@link PasarelaNoDisponibleException} (tiempo
 * agotado, error 5xx, red).
 */
public interface TarjetasPasarelaPort {

    /** Nombre corto de la pasarela, por ejemplo {@code openpay}; es la clave con que se guarda el cliente. */
    String nombre();

    /**
     * Crea el cliente en la pasarela con el identificador de CrediYa como referencia externa o, si ya existía, lo
     * busca por esa referencia.
     *
     * @return identificador del cliente en la pasarela
     */
    String crearOBuscarCliente(ClienteId clienteId, String nombreCliente);

    /** Guarda en el cliente la tarjeta que corresponde al token (y a la sesión del dispositivo para el antifraude). */
    Tarjeta guardarTarjeta(String clientePasarelaId, String tokenId, String deviceSessionId);

    /** Las tarjetas guardadas del cliente; vacía si no tiene ninguna. */
    List<Tarjeta> listarTarjetas(String clientePasarelaId);

    /**
     * Borra una tarjeta del cliente.
     *
     * @throws co.crediya.cartera.domain.RecursoNoEncontradoException si el cliente no tiene esa tarjeta
     */
    void eliminarTarjeta(String clientePasarelaId, String tarjetaId);
}
