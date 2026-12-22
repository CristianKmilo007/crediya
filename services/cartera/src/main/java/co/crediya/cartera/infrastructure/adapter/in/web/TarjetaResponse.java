package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.domain.Tarjeta;

/**
 * Una tarjeta guardada, como la ve el frontend. Todos los campos menos {@code id} pueden ser nulos.
 *
 * @param id              identificador de la tarjeta en la pasarela
 * @param marca           código de la marca en minúsculas, por ejemplo {@code visa} o {@code mastercard}
 * @param terminacion     últimos 4 caracteres del número enmascarado
 * @param titular         nombre del titular
 * @param mesVencimiento  mes de vencimiento, por ejemplo {@code 12}
 * @param anioVencimiento año de vencimiento, por ejemplo {@code 29}
 * @param banco           banco emisor
 * @param tipo            {@code credit} o {@code debit}
 */
public record TarjetaResponse(String id, String marca, String terminacion, String titular, String mesVencimiento,
                              String anioVencimiento, String banco, String tipo) {

    public static TarjetaResponse de(Tarjeta tarjeta) {
        return new TarjetaResponse(tarjeta.id(), tarjeta.marca(), tarjeta.terminacion(), tarjeta.titular(),
                tarjeta.mesVencimiento(), tarjeta.anioVencimiento(), tarjeta.banco(), tarjeta.tipo());
    }
}
