package co.crediya.cartera.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Construye el calendario de cuotas del sistema de amortización francés (cuota fija).
 *
 * <p>Para cada cuota:
 * <pre>
 *   interés = saldo pendiente × tasa mensual          (2 decimales, HALF_EVEN)
 *   capital = cuota mensual − interés                 (lo que realmente baja la deuda)
 *   saldo   = saldo − capital
 * </pre>
 * Como el saldo baja cada mes, el interés disminuye y el capital aumenta, mientras el valor de la cuota se
 * mantiene.
 *
 * <p><b>La última cuota absorbe el redondeo.</b> La cuota mensual llega ya redondeada a 2 decimales (es el valor que
 * el cliente aceptó al radicar la solicitud) y cada interés también se redondea, así que al cabo de n meses el
 * saldo no cae exactamente a cero: quedan o sobran unos centavos. Para que los capitales sumen EXACTAMENTE el monto
 * prestado, la última cuota paga todo el saldo restante: {@code capital = saldo} y
 * {@code valor = saldo + interés}. Normalmente difiere de la cuota fija en pocos centavos.
 */
final class CalendarioFrances {

    private CalendarioFrances() {
    }

    /**
     * @param fechaDesembolso fecha de calendario del desembolso; la cuota {@code n} vence {@code n} meses después
     */
    static List<Cuota> construir(Dinero monto, int plazoMeses, TasaInteres tasa, Dinero cuotaMensual,
                                 LocalDate fechaDesembolso) {
        BigDecimal tasaMensual = tasa.mensualFraccion();
        List<Cuota> cuotas = new ArrayList<>(plazoMeses);
        Dinero saldo = monto;
        for (int numero = 1; numero <= plazoMeses; numero++) {
            Dinero interes = saldo.multiplicarPor(tasaMensual);
            Dinero capital;
            Dinero valor;
            if (numero == plazoMeses) {
                capital = saldo;
                valor = saldo.sumar(interes);
            } else {
                if (!cuotaMensual.esMayorQue(interes)) {
                    throw new IllegalArgumentException(
                            "La cuota mensual " + cuotaMensual.valor() + " no cubre el interés " + interes.valor()
                                    + " de la cuota " + numero);
                }
                capital = cuotaMensual.restar(interes);
                if (capital.esMayorQue(saldo)) {
                    throw new IllegalArgumentException(
                            "La cuota mensual " + cuotaMensual.valor() + " es demasiado alta para el saldo");
                }
                valor = cuotaMensual;
            }
            // Se suma a la fecha del desembolso (no a la cuota anterior) para que el día del mes no se vaya
            // corriendo: un desembolso el 31 de enero vence el 28 de febrero y el 31 de marzo, no el 28 de marzo.
            cuotas.add(new Cuota(numero, fechaDesembolso.plusMonths(numero), valor, capital, interes));
            saldo = saldo.restar(capital);
        }
        return cuotas;
    }
}
