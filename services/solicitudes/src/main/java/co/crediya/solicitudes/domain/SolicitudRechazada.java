package co.crediya.solicitudes.domain;

import java.time.Instant;

/** Hecho: un analista rechazó la solicitud, con el motivo. El servicio de notificaciones avisa al cliente. */
public record SolicitudRechazada(
        SolicitudId solicitudId,
        ClienteId clienteId,
        String motivo,
        Instant ocurridoEn) implements EventoSolicitud {
}
