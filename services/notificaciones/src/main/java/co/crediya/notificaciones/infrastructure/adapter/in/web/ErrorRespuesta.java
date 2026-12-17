package co.crediya.notificaciones.infrastructure.adapter.in.web;

import java.util.List;

/**
 * Cuerpo JSON de toda respuesta de error de la API, igual en todos los servicios de CrediYa:
 * {@code {"codigo": "...", "mensaje": "...", "detalles": ["..."]}}.
 *
 * <p>El frontend decide qué hacer según {@code codigo} (estable y en MAYUSCULAS_CON_GUION_BAJO); el
 * {@code mensaje} es para personas y {@code detalles} lista los campos inválidos cuando aplica.
 * Nunca incluye trazas de pila ni detalles internos.
 */
public record ErrorRespuesta(String codigo, String mensaje, List<String> detalles) {

    public static ErrorRespuesta de(String codigo, String mensaje) {
        return new ErrorRespuesta(codigo, mensaje, List.of());
    }

    public static ErrorRespuesta de(String codigo, String mensaje, List<String> detalles) {
        return new ErrorRespuesta(codigo, mensaje, detalles);
    }
}
