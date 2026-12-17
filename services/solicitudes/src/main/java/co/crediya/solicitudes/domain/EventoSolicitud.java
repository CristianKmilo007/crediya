package co.crediya.solicitudes.domain;

import java.time.Instant;

/**
 * Eventos de dominio de una solicitud: hechos que ya ocurrieron y que interesan a otros servicios.
 *
 * <p>Es una interfaz sellada ("sealed"): solo los tipos listados en {@code permits} pueden
 * implementarla. Gracias a eso, un {@code switch} sobre el evento es exhaustivo y el compilador avisa
 * si se agrega un evento nuevo y alguien olvida manejarlo. Es parecido a una unión discriminada de
 * TypeScript ({@code type Evento = Aprobada | Rechazada}).
 */
public sealed interface EventoSolicitud permits SolicitudAprobada, SolicitudRechazada {

    SolicitudId solicitudId();

    ClienteId clienteId();

    Instant ocurridoEn();
}
