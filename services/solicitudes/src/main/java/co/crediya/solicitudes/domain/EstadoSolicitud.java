package co.crediya.solicitudes.domain;

/** Ciclo de vida de una solicitud: nace PENDIENTE y termina APROBADA o RECHAZADA (estados finales). */
public enum EstadoSolicitud {
    PENDIENTE,
    APROBADA,
    RECHAZADA
}
