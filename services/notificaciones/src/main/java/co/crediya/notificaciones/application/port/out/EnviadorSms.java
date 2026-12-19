package co.crediya.notificaciones.application.port.out;

import co.crediya.notificaciones.domain.ClienteId;

/**
 * Puerto de salida: enviar un SMS al cliente.
 *
 * <p>En este proyecto el envío es simulado (un adaptador que escribe una línea en el registro). Un proveedor real, como
 * Twilio o un agregador de SMS bancarios, implementaría esta misma interfaz sin cambiar el caso de uso. Un SMS
 * no se puede deshacer, por eso el caso de uso lo llama solo cuando la notificación ya está guardada y confirmada.
 */
public interface EnviadorSms {

    /**
     * Envía el texto al cliente.
     *
     * @param destinatario cliente al que se avisa (un proveedor real resolvería su número de celular)
     * @param texto        mensaje a enviar
     * @throws RuntimeException si el proveedor falla; el caso de uso lo registra y no reintenta
     */
    void enviar(ClienteId destinatario, String texto);
}
