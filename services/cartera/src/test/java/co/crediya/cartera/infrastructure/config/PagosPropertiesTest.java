package co.crediya.cartera.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.crediya.cartera.infrastructure.config.PagosProperties.TipoPasarela;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pruebas de la validación de {@link PagosProperties}: la espera para reemplazar un intento sin cobro debe ser una
 * duración positiva, y el servicio no debe arrancar con otra cosa.
 */
class PagosPropertiesTest {

    @Test
    @DisplayName("una espera positiva se acepta y se conserva")
    void aceptaUnaEsperaPositiva() {
        PagosProperties propiedades =
                new PagosProperties(TipoPasarela.OPENPAY, "http://localhost:8080", Duration.ofSeconds(60));

        assertThat(propiedades.esperaIntentoSinCobro()).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("una espera nula, cero o negativa se rechaza con un mensaje que nombra la variable de entorno")
    void rechazaUnaEsperaInvalida() {
        for (Duration invalida : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-5)}) {
            assertThatThrownBy(() -> new PagosProperties(TipoPasarela.SIMULADA, "http://localhost:8080", invalida))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("PAGOS_ESPERA_INTENTO_SIN_COBRO")
                    .hasMessageContaining("mayor que cero");
        }
    }
}
