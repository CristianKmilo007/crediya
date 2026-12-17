package co.crediya.solicitudes.domain;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Calcula la cuota mensual fija del sistema de amortización francés.
 *
 * <pre>
 *   C = P · i / (1 − (1 + i)^−n)
 * </pre>
 * donde P es el capital prestado, i la tasa mensual (fracción) y n el número de cuotas.
 *
 * <p>Todo el cálculo se hace con {@link BigDecimal} y {@link MathContext#DECIMAL64}
 * (16 dígitos significativos), y solo al final se redondea a 2 decimales con HALF_EVEN. Redondear en
 * pasos intermedios acumularía error; por eso se difiere el redondeo.
 */
public final class CalculadoraCuota {

    private static final MathContext PRECISION = MathContext.DECIMAL64;

    private CalculadoraCuota() {
    }

    public static Dinero calcular(Dinero capital, TasaInteres tasa, PlazoMeses plazo) {
        BigDecimal i = tasa.mensualFraccion();
        BigDecimal factor = BigDecimal.ONE.add(i).pow(plazo.meses(), PRECISION);   // (1 + i)^n
        BigDecimal potenciaNegativa = BigDecimal.ONE.divide(factor, PRECISION);    // (1 + i)^-n
        BigDecimal denominador = BigDecimal.ONE.subtract(potenciaNegativa, PRECISION);
        BigDecimal cuota = capital.valor().multiply(i, PRECISION).divide(denominador, PRECISION);
        return new Dinero(cuota);
    }
}
