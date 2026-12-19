package co.crediya.solicitudes.domain;

import java.time.Instant;

/** Hecho: un analista aprobó la solicitud. El servicio de cartera lo usa para crear el crédito. */
public record SolicitudAprobada(
        SolicitudId solicitudId,
        ClienteId clienteId,
        Dinero monto,
        PlazoMeses plazo,
        TasaInteres tasa,
        Dinero cuotaMensual,
        Instant ocurridoEn) implements EventoSolicitud {
}
