package co.crediya.cartera.domain;

import java.time.Instant;

/** Hecho: el banco desembolsó el crédito aprobado. Se publica como {@code credito.desembolsado}. */
public record CreditoDesembolsado(
        CreditoId creditoId,
        SolicitudId solicitudId,
        ClienteId clienteId,
        Dinero monto,
        Instant ocurridoEn) implements EventoCredito {
}
