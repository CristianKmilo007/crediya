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
    PAGO_SIMULADO_DESHABILITADO,
    /** 409: guardar tarjetas no está disponible (modo simulado, o Openpay sin llave pública configurada). */
    TARJETAS_NO_DISPONIBLES,
    /** 409: la tarjeta ya estaba guardada en la cuenta del cliente. */
    TARJETA_YA_GUARDADA,
    /** 422: el número de la tarjeta no es válido (o es una tarjeta de prueba en un ambiente real). */
    TARJETA_NUMERO_INVALIDO,
    /** 422: la tarjeta está vencida. */
    TARJETA_VENCIDA,
    /** 422: el código de seguridad (CVV) no es válido. */
    TARJETA_CVV_INVALIDO,
    /** 422: el banco rechazó la tarjeta al guardarla. */
    TARJETA_RECHAZADA,
    /** 422: la pasarela no pudo leer la tarjeta a partir del token (inválido, vencido o ya usado). */
    TARJETA_TOKEN_INVALIDO,
    /** 404: el cliente no tiene una tarjeta guardada con ese identificador. */
    TARJETA_NO_ENCONTRADA,
    /** 409: el cliente ya tiene el máximo de tarjetas guardadas; debe borrar una para guardar otra. */
    TARJETAS_LIMITE,
    /**
     * 409: la cuota tiene una página de pago de Openpay abierta (o una de 3D Secure pendiente), y mientras siga abierta
     * no se puede pagar con una tarjeta guardada, porque el cliente podría pagar dos veces. El mensaje dice hasta cuándo.
     */
    PAGINA_DE_PAGO_ABIERTA
}
