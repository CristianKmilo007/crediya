package co.crediya.cartera.domain;

/**
 * Códigos de error de negocio de este servicio. Son parte del contrato de la API: el frontend
 * decide qué mensaje mostrar a partir del código, no del texto.
 *
 * <p>La capa web traduce cada tipo de excepción a un estado HTTP (422, 409, 404), pero el código
 * viaja desde el dominio, que es quien conoce la regla violada.
 */
public enum CodigoError {
    /** 404: el crédito no existe o pertenece a otro cliente (no se revela cuál de los dos). */
    CREDITO_NO_ENCONTRADO,
    /** 404: el crédito no tiene una cuota con ese número. */
    CUOTA_NO_ENCONTRADA,
    /** 409: el crédito ya está pagado por completo. */
    ESTADO_INVALIDO,
    /** 409: la cuota ya fue pagada. */
    CUOTA_YA_PAGADA,
    /** 409: la misma llave de idempotencia ya se usó para otro pago. */
    PAGO_DUPLICADO,
    /** 422: las cuotas se pagan en orden; hay una cuota anterior pendiente. */
    CUOTA_FUERA_DE_ORDEN,
    /**
     * 409: la transición pedida no es válida para el estado actual de un intento de pago en línea (por ejemplo,
     * aprobar uno ya rechazado). Es un código propio, distinto de {@link #ESTADO_INVALIDO}, que habla del crédito.
     */
    INTENTO_PAGO_ESTADO_INVALIDO,
    /** 409: ya existe un intento de pago pendiente para esa cuota; hay que terminarlo antes de iniciar otro. */
    PAGO_EN_CURSO,
    /** 503: la pasarela de pagos en línea no respondió o devolvió un error; el cliente puede reintentar más tarde. */
    PASARELA_NO_DISPONIBLE,
    /** 409: el pago en línea no está habilitado (el modo de pago activo es el simulado). */
    PAGO_EN_LINEA_DESHABILITADO,
    /** 409: el pago simulado no está habilitado (el modo de pago activo es una pasarela en línea). */
    PAGO_SIMULADO_DESHABILITADO
}
