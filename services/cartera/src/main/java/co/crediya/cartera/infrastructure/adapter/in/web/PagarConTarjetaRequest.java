package co.crediya.cartera.infrastructure.adapter.in.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Cuerpo de {@code POST /api/creditos/{id}/cuotas/{numero}/pago-con-tarjeta}: qué tarjeta guardada se cobra y la sesión
 * del dispositivo que el antifraude de la pasarela exige. Aquí no viaja ningún dato de la tarjeta, solo su identificador
 * en la pasarela.
 *
 * <p>Los dos campos son obligatorios y tienen un juego de caracteres y una longitud acotados, los mismos que al guardar una
 * tarjeta; así no se envía a la pasarela nada que no tenga la forma de un identificador. Tampoco se registran nunca.
 *
 * @param tarjetaId       identificador de la tarjeta, de 1 a 64 letras minúsculas y números
 * @param deviceSessionId sesión del dispositivo, de 1 a 255 letras, números, guiones y guiones bajos
 */
public record PagarConTarjetaRequest(
        @NotNull(message = "tarjetaId: es obligatorio")
        @Pattern(regexp = "^[a-z0-9]{1,64}$", message = "tarjetaId: debe tener de 1 a 64 letras minúsculas y números")
        String tarjetaId,
        @NotNull(message = "deviceSessionId: es obligatorio")
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,255}$",
                message = "deviceSessionId: debe tener de 1 a 255 letras, números, guiones y guiones bajos")
        String deviceSessionId) {

    /** No imprime los valores: no deben llegar nunca a un registro ni a un mensaje de error. */
    @Override
    public String toString() {
        return "PagarConTarjetaRequest[<oculto>]";
    }
}
