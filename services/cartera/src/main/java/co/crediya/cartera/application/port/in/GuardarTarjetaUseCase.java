package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Tarjeta;

/**
 * Puerto de entrada: un cliente guarda una tarjeta en la pasarela a partir de un token que el navegador obtuvo
 * directamente de ella (Openpay.js). El número de la tarjeta nunca llega a CrediYa.
 */
public interface GuardarTarjetaUseCase {

    /**
     * @param clienteId       cliente autenticado
     * @param nombreCliente   nombre completo del cliente, para crear su cuenta en la pasarela la primera vez (puede ser nulo)
     * @param tokenId         token de un solo uso que la pasarela entregó al navegador
     * @param deviceSessionId identificador de la sesión del dispositivo (antifraude de la pasarela)
     * @return la tarjeta guardada
     */
    Tarjeta guardar(ClienteId clienteId, String nombreCliente, String tokenId, String deviceSessionId);
}
