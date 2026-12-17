package co.crediya.cartera.application.port.out;

/**
 * Puerto de salida: reserva de llaves de idempotencia de pagos (implementado con Redis).
 *
 * <p>La llave es el encabezado {@code Idempotency-Key} que envía el cliente. La reserva es atómica ("SET NX": solo
 * escribe si la llave no existe) y caduca a las 24 horas.
 *
 * <p><b>Si el almacén no responde (Redis caído), la reserva "falla abierta":</b> {@link #reservar} devuelve
 * {@code true} y el pago continúa. Es una decisión consciente: la llave es una protección extra contra el doble
 * clic, pero la garantía de fondo está en el dominio, que nunca deja pagar dos veces la misma cuota ni
 * una cuota fuera de orden. Bloquear todos los pagos porque una dependencia auxiliar cayó sería peor que perder,
 * por un rato, la protección extra.
 */
public interface IdempotenciaPagoPort {

    /** @return {@code true} si la llave quedó reservada (o el almacén no responde); {@code false} si ya estaba reservada */
    boolean reservar(String llave);

    /** Libera la llave tras un pago fallido, para que el cliente pueda reintentar con la misma llave. */
    void liberar(String llave);
}
