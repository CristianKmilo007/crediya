package co.crediya.notificaciones.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Comprueba la regla de arranque del secreto JWT: sin secreto, o con menos de 32 caracteres, la
 * configuración es inválida y Spring no deja arrancar el servicio.
 */
class JwtPropertiesTest {

    private final Validator validador = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("un secreto vacío o ausente es inválido")
    void secretoVacio() {
        assertThat(validador.validate(new JwtProperties(""))).isNotEmpty();
        assertThat(validador.validate(new JwtProperties(null))).isNotEmpty();
    }

    @Test
    @DisplayName("un secreto de menos de 32 caracteres es inválido")
    void secretoCorto() {
        assertThat(validador.validate(new JwtProperties("a".repeat(31)))).isNotEmpty();
    }

    @Test
    @DisplayName("un secreto de 32 caracteres o más es válido")
    void secretoSuficiente() {
        assertThat(validador.validate(new JwtProperties("a".repeat(32)))).isEmpty();
        assertThat(validador.validate(new JwtProperties("b".repeat(64)))).isEmpty();
    }
}
