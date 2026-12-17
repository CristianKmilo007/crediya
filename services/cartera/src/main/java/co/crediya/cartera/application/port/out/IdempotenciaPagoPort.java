package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;

/**
 * Puerto de salida: reserva de llaves de idempotencia de pagos (implementado con Redis).
 *
 * <p>La llave es el encabezado {@code Idempotency-Key} que envía el cliente, y se reserva SIEMPRE junto con el
 * identificador del cliente autenticado: la clave real en el almacén es {@code <clienteId>:<Idempotency-Key>}.
 * Así dos clientes pueden usar la misma llave (por ejemplo "pago-1") sin estorbarse, y un cliente no puede averiguar
 * qué llaves usan los demás (con una llave global, el 409 delataba que otra persona ya la había usado).
 *
 * <p>La reserva es atómica ("SET NX": solo escribe si la llave no existe) y caduca a las 24 horas.
 *
 * <p><b>Si el almacén no responde (Redis caído), la reserva "falla abierta":</b> {@link #reservar} devuelve
 * {@code true} y el pago continúa. Es una decisión consciente: la llave es una protección extra contra el doble
 * clic, pero la garantía de fondo está en el dominio, que nunca deja pagar dos veces la misma cuota ni
 * una cuota fuera de orden. Bloquear todos los pagos porque una dependencia auxiliar cayó sería peor que perder,
 * por un rato, la protección extra.
 */
public interface IdempotenciaPagoPort {

    /**
     * @return {@code true} si la llave quedó reservada para ese cliente (o el almacén no responde); {@code false} si
     *         ese mismo cliente ya la había reservado
     */
    boolean reservar(ClienteId clienteId, String llave);

    /** Libera la llave del cliente tras un pago fallido, para que pueda reintentar con la misma llave. */
    void liberar(ClienteId clienteId, String llave);
}
