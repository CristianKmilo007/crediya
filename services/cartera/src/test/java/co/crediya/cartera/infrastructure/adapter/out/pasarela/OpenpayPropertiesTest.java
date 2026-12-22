package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * Pruebas de la llave pública de {@link OpenpayProperties}: es opcional, debe empezar por {@code pk_}, no puede ser la
 * llave privada y ningún mensaje de error imprime una llave.
 */
class OpenpayPropertiesTest {

    private static final String PRIVADA = "sk_secreta_de_prueba";

    private static OpenpayProperties con(String privada, String publica, String url) {
        return new OpenpayProperties("mprueba", privada, publica, url, "example.com", Duration.ofSeconds(5),
                Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("sin llave pública (nula, vacía o en blanco) se acepta y no hay tarjetas")
    void esOpcional() {
        for (String vacia : new String[] {null, "", "   "}) {
            assertThat(con(PRIVADA, vacia, "https://sandbox-api.openpay.co").tieneLlavePublica()).isFalse();
        }
    }

    @Test
    @DisplayName("una llave pk_ se acepta")
    void aceptaUnaLlavePublica() {
        OpenpayProperties propiedades = con(PRIVADA, "pk_publica_de_prueba", "https://sandbox-api.openpay.co");

        assertThat(propiedades.tieneLlavePublica()).isTrue();
        assertThat(propiedades.llavePublica()).isEqualTo("pk_publica_de_prueba");
    }

    @ParameterizedTest(name = "llave pública {0}")
    @CsvSource({"sk_otra_llave_privada", "sk_secreta_de_prueba", "otra_cosa", "PK_mayusculas"})
    @DisplayName("una llave que empieza por sk_, igual a la privada o sin el prefijo pk_ impide arrancar, sin imprimir ninguna llave")
    void rechazaLlavesInvalidas(String publica) {
        assertThatThrownBy(() -> con(PRIVADA, publica, "https://sandbox-api.openpay.co"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OPENPAY_PUBLIC_KEY")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(PRIVADA).doesNotContain(publica));
    }

    @Test
    @DisplayName("una llave pública igual a la privada se rechaza aunque la privada no empiece por sk_")
    void rechazaLaMismaLlave() {
        assertThatThrownBy(() -> con("pk_igual", "pk_igual", "https://sandbox-api.openpay.co"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OPENPAY_PUBLIC_KEY")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("pk_igual"));
    }

    @ParameterizedTest(name = "{0} -> sandbox {1}")
    @CsvSource({
            "https://sandbox-api.openpay.co, true",
            "https://SANDBOX-api.openpay.co/v1, true",
            "https://api.openpay.co, false",
            "https://sandbox.example.com, false",
            "https://api.openpay.co/sandbox-api, false"})
    @DisplayName("sandbox es verdadero solo si el nombre del servidor empieza por sandbox-")
    void detectaElSandbox(String url, boolean esperado) {
        assertThat(con(PRIVADA, null, url).esSandbox()).isEqualTo(esperado);
    }

    @Test
    @DisplayName("enlazada desde la configuración: sin llave pública queda vacía, con ella se conserva, y toString no imprime llaves")
    void seEnlazaDesdeLaConfiguracion() {
        OpenpayProperties sin = new Binder(new MapConfigurationPropertySource(
                Map.of("crediya.pagos.openpay.private-key", PRIVADA))).bind("crediya.pagos.openpay",
                OpenpayProperties.class).get();
        assertThat(sin.tieneLlavePublica()).isFalse();

        OpenpayProperties con = new Binder(new MapConfigurationPropertySource(
                Map.of("crediya.pagos.openpay.private-key", PRIVADA,
                        "crediya.pagos.openpay.llave-publica", "pk_publica_de_prueba")))
                .bind("crediya.pagos.openpay", OpenpayProperties.class).get();
        assertThat(con.llavePublica()).isEqualTo("pk_publica_de_prueba");
        assertThat(con.toString()).doesNotContain(PRIVADA).doesNotContain("pk_publica_de_prueba");

        assertThatThrownBy(() -> new Binder(new MapConfigurationPropertySource(
                Map.of("crediya.pagos.openpay.private-key", PRIVADA,
                        "crediya.pagos.openpay.llave-publica", PRIVADA)))
                .bind("crediya.pagos.openpay", OpenpayProperties.class).get())
                .hasStackTraceContaining("OPENPAY_PUBLIC_KEY");
    }
}
