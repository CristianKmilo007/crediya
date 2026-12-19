package co.crediya.cartera.domain;

import java.util.UUID;

/**
 * Identificador de la solicitud aprobada que originó un crédito. La solicitud pertenece al contexto de
 * "solicitudes"; cartera solo guarda su identificador como referencia (nunca navega a la solicitud).
 * Cada crédito tiene como máximo una solicitud, y viceversa.
 */
public record SolicitudId(UUID valor) {

    public SolicitudId {
        if (valor == null) {
            throw new IllegalArgumentException("El identificador de la solicitud es obligatorio");
        }
    }

    public static SolicitudId de(String texto) {
        return new SolicitudId(UUID.fromString(texto));
    }

    @Override
    public String toString() {
        return valor.toString();
    }
}
