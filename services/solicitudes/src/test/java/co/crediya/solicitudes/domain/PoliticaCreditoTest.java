package co.crediya.solicitudes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pruebas de los rangos de la política de crédito y de la regla del 30 % de los ingresos. */
class PoliticaCreditoTest {

    @Test
    @DisplayName("acepta los extremos inclusivos de monto y plazo")
    void aceptaExtremos() {
        assertThatCode(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(1_000_000), new PlazoMeses(6)))
                .doesNotThrowAnyException();
        assertThatCode(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(50_000_000), new PlazoMeses(60)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rechaza un monto por debajo del mínimo o por encima del máximo")
    void rechazaMontoFueraDeRango() {
        assertThatThrownBy(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(999_999), new PlazoMeses(12)))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.MONTO_FUERA_DE_RANGO);
        assertThatThrownBy(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(50_000_001), new PlazoMeses(12)))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.MONTO_FUERA_DE_RANGO);
    }

    @Test
    @DisplayName("rechaza un plazo por debajo del mínimo o por encima del máximo")
    void rechazaPlazoFueraDeRango() {
        assertThatThrownBy(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(5_000_000), new PlazoMeses(5)))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PLAZO_FUERA_DE_RANGO);
        assertThatThrownBy(() -> PoliticaCredito.validarMontoYPlazo(Dinero.pesos(5_000_000), new PlazoMeses(61)))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PLAZO_FUERA_DE_RANGO);
    }

    @Test
    @DisplayName("la cuota es pagable si no supera el 30 % de los ingresos (límite inclusivo)")
    void capacidadDePago() {
        Dinero ingresos = Dinero.pesos(1_000_000);

        assertThat(PoliticaCredito.cuotaEsPagable(Dinero.pesos(300_000), ingresos)).isTrue();
        assertThat(PoliticaCredito.cuotaEsPagable(new Dinero(new java.math.BigDecimal("300000.01")), ingresos)).isFalse();
    }
}
