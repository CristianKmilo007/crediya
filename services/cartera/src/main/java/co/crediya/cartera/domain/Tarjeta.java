package co.crediya.cartera.domain;

import java.util.Objects;

/**
 * Una tarjeta que el cliente guardó en la pasarela de pagos. CrediYa nunca ve el número completo: la pasarela solo
 * entrega los últimos dígitos, y cualquier dato puede faltar, así que todos los campos menos el identificador pueden
 * ser nulos.
 *
 * @param id              identificador de la tarjeta en la pasarela
 * @param marca           código de la marca tal como lo entrega la pasarela, en minúsculas ({@code visa}, {@code mastercard}...)
 * @param terminacion     últimos 4 caracteres del número enmascarado
 * @param titular         nombre del titular
 * @param mesVencimiento  mes de vencimiento, por ejemplo {@code 12}
 * @param anioVencimiento año de vencimiento, por ejemplo {@code 29}
 * @param banco           nombre del banco emisor
 * @param tipo            {@code credit} o {@code debit}, en minúsculas
 */
public record Tarjeta(String id, String marca, String terminacion, String titular, String mesVencimiento,
                      String anioVencimiento, String banco, String tipo) {

    public Tarjeta {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("El identificador de la tarjeta es obligatorio");
        }
    }

    /**
     * Indica si este registro repite a {@code otra}: tiene otro identificador, pero la misma marca, terminación y
     * vencimiento. El titular no cuenta, porque se puede escribir de varias formas. Sin terminación no se puede saber, y
     * se responde que no.
     */
    public boolean repite(Tarjeta otra) {
        return !id.equals(otra.id)
                && terminacion != null && terminacion.equals(otra.terminacion)
                && Objects.equals(marca, otra.marca)
                && Objects.equals(mesVencimiento, otra.mesVencimiento)
                && Objects.equals(anioVencimiento, otra.anioVencimiento);
    }
}
