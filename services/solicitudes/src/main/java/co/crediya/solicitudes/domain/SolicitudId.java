package co.crediya.solicitudes.domain;

import java.util.UUID;

/**
 * Identificador de una solicitud de crédito. Se genera en la aplicación (UUID) y no en la
 * base de datos, para conocerlo antes de guardar y poder incluirlo en los eventos.
 */
public record SolicitudId(UUID valor) {

    public SolicitudId {
        if (valor == null) {
            throw new IllegalArgumentException("El identificador de la solicitud es obligatorio");
        }
    }

    public static SolicitudId nuevo() {
        return new SolicitudId(UUID.randomUUID());
    }

    public static SolicitudId de(String texto) {
        return new SolicitudId(UUID.fromString(texto));
    }

    @Override
    public String toString() {
        return valor.toString();
    }
}
