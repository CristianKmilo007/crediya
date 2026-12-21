package co.crediya.cartera.domain;

import java.util.UUID;

/**
 * Identificador de un intento de pago en línea. Se genera en la aplicación (UUID) y no en la base de datos, para
 * conocerlo antes de guardar: el mismo valor viaja a la pasarela como referencia del cobro (el {@code order_id} de
 * Openpay) y permite reconocer el intento cuando el cliente regresa al sitio.
 */
public record IntentoPagoId(UUID valor) {

    public IntentoPagoId {
        if (valor == null) {
            throw new IllegalArgumentException("El identificador del intento de pago es obligatorio");
        }
    }

    public static IntentoPagoId nuevo() {
        return new IntentoPagoId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return valor.toString();
    }
}
