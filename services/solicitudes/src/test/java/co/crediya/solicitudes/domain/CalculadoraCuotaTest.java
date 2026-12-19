package co.crediya.solicitudes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Pruebas de la cuota del sistema francés, C = P · i / (1 − (1 + i)^−n).
 *
 * <p>Los valores esperados de la tabla se calcularon fuera del código, con aritmética decimal
 * de 40 dígitos, a la tasa semilla de 24,50 % E.A. (tasa mensual 1,842905 %). Sirven como
 * "valores de oro": si alguien cambia la fórmula o el redondeo, estas pruebas fallan.
 */
class CalculadoraCuotaTest {

    private static final TasaInteres TASA_SEMILLA = TasaInteres.deTexto("24.50");

    @ParameterizedTest(name = "{0} COP a {1} meses -> cuota {2}")
    @CsvSource({
            "10000000, 12, 936496.68",
            "1000000, 6, 177580.51",
            "50000000, 60, 1384212.91",
            "5000000, 36, 191249.50"
    })
    @DisplayName("coincide con los valores de referencia")
    void valoresDeReferencia(long monto, int meses, String esperada) {
        Dinero cuota = CalculadoraCuota.calcular(Dinero.pesos(monto), TASA_SEMILLA, new PlazoMeses(meses));

        assertThat(cuota.valor()).isEqualByComparingTo(new BigDecimal(esperada));
        assertThat(cuota.valor().scale()).isEqualTo(2);
    }

    @ParameterizedTest(name = "{0} COP a {1} meses y {2} % E.A.")
    @CsvSource({
            "2000000, 6, 10.00",
            "7500000, 24, 24.50",
            "30000000, 48, 30.00",
            "1000000, 60, 1.50"
    })
    @DisplayName("coincide con un cálculo independiente en double (tolerancia de un centavo)")
    void coincideConCalculoIndependiente(long monto, int meses, String ea) {
        TasaInteres tasa = TasaInteres.deTexto(ea);

        Dinero cuota = CalculadoraCuota.calcular(Dinero.pesos(monto), tasa, new PlazoMeses(meses));

        // Cálculo independiente: otra forma de escribir la fórmula, con double y sin BigDecimal.
        double i = Math.pow(1 + Double.parseDouble(ea) / 100, 1.0 / 12) - 1;
        double esperada = monto * i / (1 - Math.pow(1 + i, -meses));
        assertThat(cuota.valor().doubleValue()).isCloseTo(esperada, within(0.01));
    }

    @Test
    @DisplayName("el total de las cuotas es mayor que el capital (se pagan intereses)")
    void totalMayorQueCapital() {
        Simulacion simulacion = Simulacion.calcular(Dinero.pesos(10_000_000), new PlazoMeses(12), TASA_SEMILLA);

        assertThat(simulacion.totalAPagar().valor()).isEqualByComparingTo("11237960.16"); // 936496.68 x 12
        assertThat(simulacion.totalAPagar().esMayorQue(simulacion.monto())).isTrue();
    }
}
