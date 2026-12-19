package co.crediya.solicitudes.domain;

/**
 * Códigos de error de negocio de este servicio. Son parte del contrato de la API: el frontend
 * decide qué mensaje mostrar a partir del código, no del texto.
 *
 * <p>La capa web traduce cada tipo de excepción a un estado HTTP (422, 409, 404), pero el código
 * viaja desde el dominio, que es quien conoce la regla violada.
 */
public enum CodigoError {
    MONTO_FUERA_DE_RANGO,
    PLAZO_FUERA_DE_RANGO,
    CAPACIDAD_DE_PAGO_INSUFICIENTE,
    ESTADO_INVALIDO,
    SOLICITUD_NO_ENCONTRADA
}
