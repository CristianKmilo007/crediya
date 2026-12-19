package co.crediya.notificaciones.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Un aviso para el cliente: qué pasó ({@link #tipo}), el texto que se le muestra y se le envía por SMS
 * ({@link #mensaje}) y cuándo ocurrió el hecho ({@link #ocurridoEn}).
 *
 * <p>El texto lo escribe el dominio, no la capa web ni el oyente de eventos: es lenguaje del negocio (tono, fórmulas de
 * cortesía, formato de los montos) y debe ser el mismo se consulte por la API o se envíe por SMS. Se trata al cliente
 * de usted, como lo hacen los bancos colombianos.
 *
 * <p>Se crea con una de las cuatro fábricas estáticas ({@link #solicitudAprobada}, {@link #solicitudRechazada},
 * {@link #creditoDesembolsado}, {@link #pagoAplicado}); cada una valida sus datos. Un dato inválido lanza
 * {@link IllegalArgumentException}: el oyente de eventos la deja salir y el mensaje termina, tras los reintentos, en la
 * cola de mensajes muertos.
 *
 * <p>{@code eventoId} es el identificador del evento que la originó. Garantiza que un evento entregado dos veces
 * produzca una sola notificación (la base de datos lo tiene como UNIQUE).
 *
 * @param id          identificador propio de la notificación
 * @param eventoId    identificador del evento de dominio que la originó (único)
 * @param clienteId   a quién se avisa
 * @param tipo        qué hecho se notifica
 * @param mensaje     texto en español, dirigido al cliente de usted
 * @param ocurridoEn  instante en que ocurrió el hecho (el del evento, no el del procesamiento)
 */
public record Notificacion(UUID id, UUID eventoId, ClienteId clienteId, TipoNotificacion tipo, String mensaje,
                           Instant ocurridoEn) {

    /** Largo máximo del motivo de un rechazo: el que solicitudes acepta al rechazar una solicitud. */
    public static final int MOTIVO_MAXIMO = 500;

    /**
     * Largo máximo del mensaje, igual al de la columna {@code mensaje}. El texto fijo más largo (el del rechazo) mide
     * unos 50 caracteres; sumados a un motivo de 500 caben con holgura.
     */
    public static final int MENSAJE_MAXIMO = 600;

    public Notificacion {
        if (id == null || eventoId == null || clienteId == null || tipo == null || ocurridoEn == null) {
            throw new IllegalArgumentException("La notificación necesita id, evento, cliente, tipo y fecha");
        }
        if (mensaje == null || mensaje.isBlank()) {
            throw new IllegalArgumentException("El mensaje de la notificación es obligatorio");
        }
        if (mensaje.length() > MENSAJE_MAXIMO) {
            throw new IllegalArgumentException("El mensaje no puede superar " + MENSAJE_MAXIMO + " caracteres");
        }
    }

    /** Aviso de que la solicitud fue aprobada, con el monto y la cuota mensual. */
    public static Notificacion solicitudAprobada(UUID eventoId, Instant ocurridoEn, ClienteId clienteId, Dinero monto,
                                                 Dinero cuotaMensual) {
        exigirPositivo(monto, "monto");
        exigirPositivo(cuotaMensual, "cuota mensual");
        return nueva(eventoId, ocurridoEn, clienteId, TipoNotificacion.SOLICITUD_APROBADA,
                "Su solicitud de crédito por " + monto.comoPesos() + " fue aprobada. Cuota mensual: "
                        + cuotaMensual.comoPesos() + ".");
    }

    /** Aviso de que la solicitud fue rechazada, con el motivo que escribió el analista. */
    public static Notificacion solicitudRechazada(UUID eventoId, Instant ocurridoEn, ClienteId clienteId,
                                                  String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("El motivo del rechazo es obligatorio");
        }
        String limpio = motivo.strip();
        if (limpio.length() > MOTIVO_MAXIMO) {
            throw new IllegalArgumentException("El motivo del rechazo no puede superar " + MOTIVO_MAXIMO + " caracteres");
        }
        return nueva(eventoId, ocurridoEn, clienteId, TipoNotificacion.SOLICITUD_RECHAZADA,
                "Su solicitud de crédito fue rechazada. Motivo: " + limpio);
    }

    /** Aviso de que el crédito ya fue desembolsado. */
    public static Notificacion creditoDesembolsado(UUID eventoId, Instant ocurridoEn, ClienteId clienteId,
                                                   Dinero monto) {
        exigirPositivo(monto, "monto");
        return nueva(eventoId, ocurridoEn, clienteId, TipoNotificacion.CREDITO_DESEMBOLSADO,
                "Su crédito por " + monto.comoPesos() + " fue desembolsado.");
    }

    /** Aviso de que se recibió el pago de una cuota, con el saldo que queda por pagar. */
    public static Notificacion pagoAplicado(UUID eventoId, Instant ocurridoEn, ClienteId clienteId, int numeroCuota,
                                            Dinero valor, Dinero saldoPendiente) {
        if (numeroCuota < 1) {
            throw new IllegalArgumentException("El número de la cuota debe ser al menos 1");
        }
        exigirPositivo(valor, "valor del pago");
        if (saldoPendiente == null) {
            throw new IllegalArgumentException("El saldo pendiente es obligatorio");
        }
        return nueva(eventoId, ocurridoEn, clienteId, TipoNotificacion.PAGO_APLICADO,
                "Recibimos su pago de la cuota " + numeroCuota + " por " + valor.comoPesos() + ". Saldo pendiente: "
                        + saldoPendiente.comoPesos() + ".");
    }

    private static Notificacion nueva(UUID eventoId, Instant ocurridoEn, ClienteId clienteId, TipoNotificacion tipo,
                                      String mensaje) {
        return new Notificacion(UUID.randomUUID(), eventoId, clienteId, tipo, mensaje, ocurridoEn);
    }

    private static void exigirPositivo(Dinero dinero, String nombre) {
        if (dinero == null || dinero.esCero()) {
            throw new IllegalArgumentException("El " + nombre + " debe ser mayor que cero");
        }
    }
}
