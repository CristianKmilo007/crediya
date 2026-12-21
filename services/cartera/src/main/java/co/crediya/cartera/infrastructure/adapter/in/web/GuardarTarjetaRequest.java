package co.crediya.cartera.infrastructure.adapter.in.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Cuerpo de {@code POST /api/creditos/tarjetas}: lo que Openpay.js entregó al navegador. La tarjeta nunca viaja
 * aquí: solo un token de un solo uso y el identificador de la sesión del dispositivo (antifraude).
 *
 * <p>Los dos campos son obligatorios y tienen un juego de caracteres y una longitud acotados; así no se envía a la
 * pasarela nada que no tenga la forma de un token. Tampoco se registra nunca.
 *
 * @param tokenId         token de la tarjeta, de 1 a 64 letras y números
 * @param deviceSessionId sesión del dispositivo, de 1 a 255 letras, números, guiones y guiones bajos
 */
public record GuardarTarjetaRequest(
        @NotNull(message = "tokenId: es obligatorio")
        @Pattern(regexp = "^[A-Za-z0-9]{1,64}$", message = "tokenId: debe tener de 1 a 64 letras y números")
        String tokenId,
        @NotNull(message = "deviceSessionId: es obligatorio")
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,255}$",
                message = "deviceSessionId: debe tener de 1 a 255 letras, números, guiones y guiones bajos")
        String deviceSessionId) {

    /** No imprime los valores: un token no debe llegar nunca a un registro ni a un mensaje de error. */
    @Override
    public String toString() {
        return "GuardarTarjetaRequest[<oculto>]";
    }
}
