package co.crediya.cartera.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pruebas de los objetos de valor {@link Dinero} y {@link TasaInteres}. */
class DineroTest {

    @Test
    @DisplayName("el dinero siempre tiene 2 decimales y redondea HALF_EVEN")
    void escalaYRedondeo() {
        assertThat(new Dinero(new BigDecimal("10")).valor().toPlainString()).isEqualTo("10.00");
        // Empate exacto: se redondea hacia el par más cercano.
        assertThat(new Dinero(new BigDecimal("0.125")).valor()).isEqualByComparingTo("0.12");
        assertThat(new Dinero(new BigDecimal("0.135")).valor()).isEqualByComparingTo("0.14");
    }

    @Test
    @DisplayName("el dinero no puede ser nulo ni negativo")
    void rechazaInvalidos() {
        assertThatThrownBy(() -> new Dinero(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Dinero(new BigDecimal("-0.01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Dinero.pesos(1).restar(Dinero.pesos(2))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("suma, resta, multiplicación por una tasa y comparaciones")
    void operaciones() {
        assertThat(Dinero.pesos(5).sumar(Dinero.pesos(3))).isEqualTo(Dinero.pesos(8));
        assertThat(Dinero.pesos(5).restar(Dinero.pesos(3))).isEqualTo(Dinero.pesos(2));
        assertThat(Dinero.pesos(1_000_000).multiplicarPor(new BigDecimal("0.018429"))).isEqualTo(Dinero.pesos(18_429));
        assertThat(Dinero.pesos(2).esMayorQue(Dinero.pesos(1))).isTrue();
        assertThat(Dinero.pesos(1).esMenorQue(Dinero.pesos(2))).isTrue();
        assertThat(Dinero.CERO.esCero()).isTrue();
    }

    @Test
    @DisplayName("la tasa mensual equivalente de 24,50 % E.A. es 1,8429 %")
    void tasaMensual() {
        TasaInteres tasa = TasaInteres.deTexto("24.50");

        assertThat(tasa.mensualPorcentaje()).isEqualByComparingTo("1.8429");
        assertThat(tasa.mensualFraccion().scale()).isEqualTo(TasaInteres.ESCALA_TASA_MENSUAL);
    }

    @Test
    @DisplayName("la tasa debe estar entre 0 y 100 exclusivos")
    void tasaInvalida() {
        assertThatThrownBy(() -> TasaInteres.deTexto("0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TasaInteres.deTexto("100")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TasaInteres(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
