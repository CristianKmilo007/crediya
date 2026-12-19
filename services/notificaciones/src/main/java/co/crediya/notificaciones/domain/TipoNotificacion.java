package co.crediya.notificaciones.domain;

/**
 * Los cuatro hechos del ciclo de un crédito de los que se avisa al cliente. Cada uno corresponde a un evento de
 * dominio que publican los otros servicios:
 *
 * <ul>
 *   <li>{@link #SOLICITUD_APROBADA}: {@code solicitud.aprobada} (lo publica solicitudes).</li>
 *   <li>{@link #SOLICITUD_RECHAZADA}: {@code solicitud.rechazada} (solicitudes).</li>
 *   <li>{@link #CREDITO_DESEMBOLSADO}: {@code credito.desembolsado} (cartera).</li>
 *   <li>{@link #PAGO_APLICADO}: {@code pago.aplicado} (cartera).</li>
 * </ul>
 *
 * <p>El nombre del valor es el que ve el frontend en el campo {@code tipo} de la API y el que se guarda en la base de
 * datos, así que no se debe renombrar sin una migración. Equivale a una unión de literales de TypeScript:
 * {@code 'SOLICITUD_APROBADA' | 'SOLICITUD_RECHAZADA' | ...}.
 */
public enum TipoNotificacion {
    SOLICITUD_APROBADA,
    SOLICITUD_RECHAZADA,
    CREDITO_DESEMBOLSADO,
    PAGO_APLICADO
}
