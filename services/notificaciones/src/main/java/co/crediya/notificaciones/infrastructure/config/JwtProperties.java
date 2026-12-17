package co.crediya.notificaciones.infrastructure.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuración tipada de los tokens JWT (prefijo {@code crediya.jwt}).
 *
 * <p>{@code @Validated} hace que Spring valide estas restricciones al arrancar: si {@code JWT_SECRET} falta
 * o tiene menos de 32 caracteres (256 bits, el mínimo para HS256), el servicio NO arranca y el mensaje de
 * error nombra la propiedad. Es mejor fallar al inicio que aceptar una configuración insegura.
 *
 * <p>Notificaciones solo VALIDA tokens (los emite el servicio de solicitudes con el mismo secreto), así que no necesita
 * la vigencia de los tokens.
 *
 * @param secret secreto compartido para validar la firma de los tokens (mínimo 32 caracteres)
 */
@Validated
@ConfigurationProperties(prefix = "crediya.jwt")
public record JwtProperties(
        @NotBlank @Size(min = 32, message = "debe tener al menos 32 caracteres") String secret) {
}
