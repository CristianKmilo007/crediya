package co.crediya.cartera.domain;

/**
 * Estado de un {@link IntentoPago}. Un intento nace PENDIENTE y termina en uno de los otros tres estados, que son
 * finales: ninguno vuelve a PENDIENTE. Para reintentar, se crea un intento nuevo.
 */
public enum EstadoIntentoPago {
    /** El cobro fue creado (o está por crearse) en la pasarela y aún no se conoce su resultado. */
    PENDIENTE,
    /** La pasarela confirmó el cobro como completado; el pago ya se aplicó a la cuota. */
    APROBADO,
    /** La pasarela informó que el cobro fue rechazado, fallido o cancelado; la cuota sigue sin pagar. */
    RECHAZADO,
    /** No se pudo crear el cobro en la pasarela (error técnico); nunca se mostró un formulario de pago al cliente. */
    FALLIDO
}
