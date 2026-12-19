package co.crediya.cartera.domain;

import java.util.UUID;

/**
 * Identificador de un crédito desembolsado. Se genera en la aplicación (UUID) y no en la
 * base de datos, para conocerlo antes de guardar y poder incluirlo en los eventos.
 */
public record CreditoId(UUID valor) {

    public CreditoId {
        if (valor == null) {
            throw new IllegalArgumentException("El identificador del crédito es obligatorio");
        }
    }

    public static CreditoId nuevo() {
        return new CreditoId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return valor.toString();
    }
}
