package co.crediya.cartera.domain;

import java.time.Instant;

/**
 * Eventos de dominio de un crédito: hechos que ya ocurrieron y que interesan a otros servicios
 * (por ejemplo, notificaciones envía un mensaje al cliente).
 *
 * <p>Es una interfaz sellada ("sealed"): solo los tipos listados en {@code permits} pueden
 * implementarla. Gracias a eso, un {@code switch} sobre el evento es exhaustivo y el compilador avisa
 * si se agrega un evento nuevo y alguien olvida manejarlo. Es parecido a una unión discriminada de
 * TypeScript ({@code type Evento = Desembolsado | PagoAplicado}).
 */
public sealed interface EventoCredito permits CreditoDesembolsado, PagoAplicado {

    CreditoId creditoId();

    ClienteId clienteId();

    Instant ocurridoEn();
}
