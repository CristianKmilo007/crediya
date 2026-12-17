package co.crediya.solicitudes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pruebas del objeto de valor Dinero: escala, redondeo bancario y rechazo de valores inválidos. */
class DineroTest {

    @Test
    @DisplayName("siempre tiene dos decimales")
    void tieneDosDecimales() {
        assertThat(Dinero.pesos(1_000_000).valor()).hasToString("1000000.00");
        assertThat(new Dinero(new BigDecimal("12.5")).valor()).hasToString("12.50");
    }

    @Test
    @DisplayName("redondea con HALF_EVEN: los empates van al par más cercano")
    void redondeaConHalfEven() {
        assertThat(new Dinero(new BigDecimal("0.125")).valor()).hasToString("0.12");  // 2 es par
        assertThat(new Dinero(new BigDecimal("0.135")).valor()).hasToString("0.14");  // 4 es par
        assertThat(new Dinero(new BigDecimal("0.1251")).valor()).hasToString("0.13"); // no es empate
    }

    @Test
    @DisplayName("rechaza valores nulos o negativos")
    void rechazaInvalidos() {
        assertThatThrownBy(() -> new Dinero(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Dinero(new BigDecimal("-0.01"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("suma, multiplica y compara")
    void operaciones() {
        Dinero a = Dinero.pesos(100);
        Dinero b = new Dinero(new BigDecimal("50.50"));

        assertThat(a.sumar(b)).isEqualTo(new Dinero(new BigDecimal("150.50")));
        assertThat(b.multiplicar(3)).isEqualTo(new Dinero(new BigDecimal("151.50")));
        assertThat(a.esMayorQue(b)).isTrue();
        assertThat(b.esMenorQue(a)).isTrue();
        assertThat(Dinero.CERO.esCero()).isTrue();
        assertThat(a.compareTo(b)).isPositive();
    }

    @Test
    @DisplayName("dos valores iguales son iguales aunque se creen con distinta escala")
    void igualdadPorValor() {
        assertThat(new Dinero(new BigDecimal("10"))).isEqualTo(new Dinero(new BigDecimal("10.00")));
    }
}
