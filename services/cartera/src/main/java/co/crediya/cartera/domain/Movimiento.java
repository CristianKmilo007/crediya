package co.crediya.cartera.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Un renglón del historial de un crédito: el desembolso o el pago de una cuota. Es inmutable: un movimiento
 * ya ocurrido nunca se corrige (si hiciera falta, se agregaría otro de signo contrario).
 *
 * @param id           identificador propio (UUID); junto con {@code ocurridoEn} ordena el historial de forma estable
 * @param tipo         DESEMBOLSO o PAGO
 * @param valor        monto desembolsado o valor de la cuota pagada
 * @param saldoDespues saldo pendiente del crédito justo después del movimiento
 * @param ocurridoEn   instante del movimiento
 * @param numeroCuota  número de la cuota pagada; nulo en el desembolso
 */
public record Movimiento(UUID id, TipoMovimiento tipo, Dinero valor, Dinero saldoDespues, Instant ocurridoEn,
                         Integer numeroCuota) {

    public Movimiento {
        if (id == null || tipo == null || valor == null || saldoDespues == null || ocurridoEn == null) {
            throw new IllegalArgumentException("El movimiento tiene campos obligatorios sin valor");
        }
        if (tipo == TipoMovimiento.PAGO && numeroCuota == null) {
            throw new IllegalArgumentException("Un pago debe indicar el número de la cuota");
        }
    }

    static Movimiento desembolso(Dinero monto, Instant ahora) {
        // Tras el desembolso la deuda es el monto completo.
        return new Movimiento(UUID.randomUUID(), TipoMovimiento.DESEMBOLSO, monto, monto, ahora, null);
    }

    static Movimiento pago(Cuota cuota, Dinero saldoDespues, Instant ahora) {
        return new Movimiento(UUID.randomUUID(), TipoMovimiento.PAGO, cuota.valor(), saldoDespues, ahora,
                cuota.numero());
    }
}
