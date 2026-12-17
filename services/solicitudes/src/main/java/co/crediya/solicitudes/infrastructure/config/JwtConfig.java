package co.crediya.solicitudes.infrastructure.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Codificador y decodificador de JWT con firma HS256 (HMAC-SHA256) a partir del secreto compartido.
 *
 * <p>El decodificador valida cada token entrante. El codificador lo usa solo el login de este servicio. Los otros
 * servicios de CrediYa tienen únicamente el decodificador (misma clave) y los mismos validadores.
 *
 * <p>Qué se valida en cada token, además de la firma:
 * <ul>
 *   <li><b>Algoritmo:</b> solo HS256. Un token con {@code alg=none} o firmado con otro algoritmo se rechaza.</li>
 *   <li><b>Vencimiento:</b> la validación estándar de Spring revisa {@code exp}, pero solo si el claim existe; un token
 *       sin {@code exp} sería válido para siempre. {@link #exigirExpiracion} lo vuelve obligatorio.</li>
 *   <li><b>{@code clienteId}:</b> los endpoints de cliente identifican a la persona por ese claim. Un token con rol
 *       CLIENTE sin {@code clienteId}, o con uno de más de 20 caracteres (el largo de la columna
 *       {@code cliente_id}), se rechaza ({@link #exigirClienteIdParaClientes}), en lugar de fallar más tarde con un
 *       error 500. Los tokens de ANALISTA no lo llevan y siguen siendo válidos.</li>
 * </ul>
 * Todo rechazo es 401 NO_AUTENTICADO.
 */
@Configuration
class JwtConfig {

    /** Clave HMAC construida con el secreto compartido; la usan el codificador y el decodificador. */
    @Bean
    SecretKey claveJwt(JwtProperties propiedades) {
        return new SecretKeySpec(propiedades.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /**
     * Decodificador que valida los tokens entrantes: firma HS256 más los validadores descritos arriba. Es el
     * equivalente a la estrategia {@code JwtStrategy} de Passport en NestJS.
     */
    @Bean
    JwtDecoder jwtDecoder(SecretKey claveJwt) {
        NimbusJwtDecoder decodificador = NimbusJwtDecoder.withSecretKey(claveJwt).macAlgorithm(MacAlgorithm.HS256).build();
        decodificador.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), exigirExpiracion(), exigirClienteIdParaClientes()));
        return decodificador;
    }

    /** Codificador que firma los tokens del login con la misma clave (HS256). Solo lo usa {@code EmisorTokens}. */
    @Bean
    JwtEncoder jwtEncoder(SecretKey claveJwt) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(claveJwt));
    }

    /** El token debe traer el claim {@code exp}. */
    static OAuth2TokenValidator<Jwt> exigirExpiracion() {
        return jwt -> jwt.getExpiresAt() == null
                ? fallo("El token no tiene fecha de expiración (exp)")
                : OAuth2TokenValidatorResult.success();
    }

    /** Largo máximo de {@code clienteId}: el de la columna {@code cliente_id VARCHAR(20)} de la base de datos. */
    static final int LARGO_MAXIMO_CLIENTE_ID = 20;

    /**
     * Si el token tiene el rol CLIENTE, debe traer un {@code clienteId} no vacío y de máximo 20 caracteres (el largo de
     * la columna). Un token firmado con un valor más largo sería válido para la firma, pero al radicar una solicitud
     * la base de datos rechazaría el valor y el cliente recibiría un error 500; así se rechaza antes como 401.
     */
    static OAuth2TokenValidator<Jwt> exigirClienteIdParaClientes() {
        return jwt -> {
            List<String> roles = jwt.getClaimAsStringList("roles");
            String clienteId = jwt.getClaimAsString("clienteId");
            boolean esCliente = roles != null && roles.contains("CLIENTE");
            if (esCliente && (clienteId == null || clienteId.isBlank())) {
                return fallo("El token de un cliente debe incluir clienteId");
            }
            if (esCliente && clienteId.length() > LARGO_MAXIMO_CLIENTE_ID) {
                return fallo("El clienteId no puede superar " + LARGO_MAXIMO_CLIENTE_ID + " caracteres");
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    private static OAuth2TokenValidatorResult fallo(String descripcion) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", descripcion, null));
    }
}
