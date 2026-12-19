package co.crediya.solicitudes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Pruebas de la tasa de interés y de su conversión de efectiva anual a mensual equivalente. */
class TasaInteresTest {

    @Test
    @DisplayName("la tasa mensual equivalente de 24,50 % E.A. es 1,8429 %")
    void tasaMensualEquivalente() {
        TasaInteres tasa = TasaInteres.deTexto("24.50");

        // Valor de referencia calculado aparte con (1,245)^(1/12) - 1 en precisión de 40 dígitos.
        assertThat(tasa.mensualPorcentaje()).isEqualByComparingTo("1.8429");
        assertThat(tasa.mensualFraccion().scale()).isGreaterThanOrEqualTo(10);
        assertThat(tasa.mensualFraccion().doubleValue()).isCloseTo(0.01842905, org.assertj.core.data.Offset.offset(1e-8));
    }

    @Test
    @DisplayName("elevar la tasa mensual a la 12 devuelve la tasa anual: (1 + i)^12 = 1 + EA")
    void consistenciaConLaTasaAnual() {
        TasaInteres tasa = TasaInteres.deTexto("24.50");

        double recuperada = Math.pow(1 + tasa.mensualFraccion().doubleValue(), 12) - 1;

        assertThat(recuperada).isCloseTo(0.245, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    @DisplayName("normaliza a dos decimales")
    void dosDecimales() {
        assertThat(new TasaInteres(new BigDecimal("24.5")).efectivaAnualPorcentaje()).hasToString("24.50");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "100", "150"})
    @DisplayName("rechaza tasas fuera del rango (0, 100)")
    void rechazaFueraDeRango(String texto) {
        assertThatThrownBy(() -> TasaInteres.deTexto(texto)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("rechaza una tasa nula")
    void rechazaNula() {
        assertThatThrownBy(() -> new TasaInteres(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
