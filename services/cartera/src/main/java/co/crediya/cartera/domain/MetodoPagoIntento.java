package co.crediya.cartera.domain;

/**
 * Cómo se paga un intento de pago en línea. Decide qué significa cada respuesta de la pasarela: una página de pago
 * alojada por Openpay admite reintentos hasta que vence, mientras que el cobro con una tarjeta guardada se resuelve de
 * una sola vez y no tiene página donde reintentar.
 */
public enum MetodoPagoIntento {
    /** El cliente paga en la página de pago de la pasarela (tarjeta, PSE o efectivo). Es el valor por defecto. */
    PAGINA,
    /** CrediYa cobra directamente a una tarjeta que el cliente guardó antes en la pasarela. */
    TARJETA_GUARDADA
}
