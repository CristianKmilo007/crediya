package co.crediya.cartera.domain;

import java.time.Instant;

/** Hecho: se pagó una cuota. Se publica como {@code pago.aplicado}; {@code saldoPendiente} es el saldo tras el pago. */
public record PagoAplicado(
        CreditoId creditoId,
        ClienteId clienteId,
        int numeroCuota,
        Dinero valor,
        Dinero saldoPendiente,
        Instant ocurridoEn) implements EventoCredito {
}
