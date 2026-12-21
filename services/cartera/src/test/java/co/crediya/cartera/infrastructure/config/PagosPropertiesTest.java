package co.crediya.cartera.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.crediya.cartera.infrastructure.config.PagosProperties.Reconciliacion;
import co.crediya.cartera.infrastructure.config.PagosProperties.TipoPasarela;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * Pruebas de la validación de {@link PagosProperties}: la espera para reemplazar un intento sin cobro, la vigencia del
 * intento y los ajustes del reconciliador deben ser positivos y coherentes entre sí, y el servicio no debe arrancar con
 * otra cosa. Cada mensaje de error debe nombrar el ajuste.
 */
class PagosPropertiesTest {

    private static final Duration ESPERA = Duration.ofSeconds(60);
    private static final Duration VIGENCIA = Duration.ofMinutes(60);

    private static Reconciliacion reconciliacion() {
        return new Reconciliacion(true, Duration.ofSeconds(60), Duration.ofMinutes(2), Duration.ofHours(24), 20);
    }

    private static PagosProperties propiedades(Duration espera, Duration vigencia, Reconciliacion reconciliacion) {
        return new PagosProperties(TipoPasarela.OPENPAY, "http://localhost:8080", espera, vigencia, reconciliacion);
    }

    @Test
    @DisplayName("valores positivos y coherentes se aceptan y se conservan")
    void aceptaValoresValidos() {
        PagosProperties propiedades = propiedades(ESPERA, VIGENCIA, reconciliacion());

        assertThat(propiedades.esperaIntentoSinCobro()).isEqualTo(ESPERA);
        assertThat(propiedades.vigenciaIntento()).isEqualTo(VIGENCIA);
        assertThat(propiedades.reconciliacion().lote()).isEqualTo(20);
    }

    @Test
    @DisplayName("una espera nula, cero o negativa se rechaza con un mensaje que nombra la variable de entorno")
    void rechazaUnaEsperaInvalida() {
        for (Duration invalida : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-5)}) {
            assertThatThrownBy(() -> propiedades(invalida, VIGENCIA, reconciliacion()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("PAGOS_ESPERA_INTENTO_SIN_COBRO")
                    .hasMessageContaining("mayor que cero");
        }
    }

    @Test
    @DisplayName("una vigencia nula, cero o negativa se rechaza con un mensaje que nombra el ajuste")
    void rechazaUnaVigenciaInvalida() {
        for (Duration invalida : new Duration[] {null, Duration.ZERO, Duration.ofMinutes(-1)}) {
            assertThatThrownBy(() -> propiedades(ESPERA, invalida, reconciliacion()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("vigencia-intento")
                    .hasMessageContaining("PAGOS_VIGENCIA_INTENTO")
                    .hasMessageContaining("mayor que cero");
        }
    }

    @Test
    @DisplayName("sin ajustes de reconciliación se rechaza")
    void rechazaReconciliacionNula() {
        assertThatThrownBy(() -> propiedades(ESPERA, VIGENCIA, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reconciliacion");
    }

    @Test
    @DisplayName("el intervalo, la edad mínima y la ventana nulos, cero o negativos se rechazan nombrando el ajuste")
    void rechazaDuracionesInvalidasDeLaReconciliacion() {
        for (Duration invalida : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-1)}) {
            assertThatThrownBy(() -> new Reconciliacion(true, invalida, Duration.ofMinutes(2), Duration.ofHours(24), 20))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reconciliacion.intervalo")
                    .hasMessageContaining("PAGOS_RECONCILIACION_INTERVALO")
                    .hasMessageContaining("mayor que cero");
            assertThatThrownBy(() -> new Reconciliacion(true, Duration.ofSeconds(60), invalida, Duration.ofHours(24), 20))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reconciliacion.edad-minima")
                    .hasMessageContaining("mayor que cero");
            assertThatThrownBy(() -> new Reconciliacion(true, Duration.ofSeconds(60), Duration.ofMinutes(2), invalida, 20))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reconciliacion.ventana")
                    .hasMessageContaining("mayor que cero");
        }
    }

    @Test
    @DisplayName("un lote cero o negativo se rechaza nombrando el ajuste")
    void rechazaUnLoteInvalido() {
        for (int invalido : new int[] {0, -3}) {
            assertThatThrownBy(() -> new Reconciliacion(true, Duration.ofSeconds(60), Duration.ofMinutes(2),
                    Duration.ofHours(24), invalido))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reconciliacion.lote")
                    .hasMessageContaining("mayor que cero");
        }
    }

    @Test
    @DisplayName("una ventana igual o menor que la vigencia se rechaza: los intentos vencidos deben seguir dentro de ella")
    void rechazaUnaVentanaQueNoCubreLaVigencia() {
        for (Duration ventana : new Duration[] {VIGENCIA, VIGENCIA.minusSeconds(1)}) {
            Reconciliacion corta = new Reconciliacion(true, Duration.ofSeconds(60), Duration.ofMinutes(2), ventana, 20);

            assertThatThrownBy(() -> propiedades(ESPERA, VIGENCIA, corta))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reconciliacion.ventana")
                    .hasMessageContaining("vigencia-intento");
        }
    }

    @Test
    @DisplayName("sin configurar nada, el enlace usa los valores por defecto: 60 min, 60 s, 2 min, 24 h y lote de 20")
    void valoresPorDefecto() {
        // Solo se configura la pasarela; todo lo demás sale de los valores por defecto declarados en el registro.
        PagosProperties enlazado = new Binder(new MapConfigurationPropertySource(
                java.util.Map.of("crediya.pagos.pasarela", "openpay")))
                .bind("crediya.pagos", PagosProperties.class).get();

        assertThat(enlazado.pasarela()).isEqualTo(TipoPasarela.OPENPAY);
        assertThat(enlazado.esperaIntentoSinCobro()).isEqualTo(Duration.ofSeconds(60));
        assertThat(enlazado.vigenciaIntento()).isEqualTo(Duration.ofMinutes(60));
        assertThat(enlazado.reconciliacion().habilitada()).isTrue();
        assertThat(enlazado.reconciliacion().intervalo()).isEqualTo(Duration.ofSeconds(60));
        assertThat(enlazado.reconciliacion().edadMinima()).isEqualTo(Duration.ofMinutes(2));
        assertThat(enlazado.reconciliacion().ventana()).isEqualTo(Duration.ofHours(24));
        assertThat(enlazado.reconciliacion().lote()).isEqualTo(20);
    }
}
