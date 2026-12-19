package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import co.crediya.solicitudes.infrastructure.config.JwtProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Emite los tokens JWT firmados con HS256 (firma simétrica con el secreto compartido).
 *
 * <p>Claims del token: {@code sub} (usuario), {@code nombre}, {@code clienteId} (solo clientes),
 * {@code roles} (lista con CLIENTE o ANALISTA), {@code iat} y {@code exp} (2 horas por defecto).
 *
 * <p>Nota para producción: un proveedor de identidad como Keycloak o Microsoft Entra ID firma con RS256
 * (clave privada que solo él tiene) y publica la clave pública en una URL JWKS; los servicios validan con
 * esa clave pública y nunca pueden emitir tokens. Con HS256 cualquier servicio que conozca el secreto
 * podría emitirlos: es aceptable en una demo, no en producción.
 */
@Component
class EmisorTokens {

    private final JwtEncoder codificador;
    private final JwtProperties propiedades;
    private final Clock reloj;

    EmisorTokens(JwtEncoder codificador, JwtProperties propiedades, Clock reloj) {
        this.codificador = codificador;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /**
     * Firma un token nuevo para el usuario ya autenticado. Siempre lleva {@code exp} (los demás servicios lo exigen)
     * y solo incluye {@code clienteId} si el usuario es un cliente: el token de un analista no lo tiene.
     */
    String emitir(UsuarioDemo usuario) {
        Instant ahora = reloj.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(usuario.usuario())
                .issuedAt(ahora)
                .expiresAt(ahora.plus(propiedades.expiracion()))
                .claim("nombre", usuario.nombre())
                .claim("roles", List.of(usuario.rol()));
        if (usuario.clienteId() != null) {
            claims.claim("clienteId", usuario.clienteId());
        }
        // El encabezado debe indicar HS256 explícitamente: por defecto Nimbus usaría RS256.
        JwsHeader encabezado = JwsHeader.with(MacAlgorithm.HS256).build();
        return codificador.encode(JwtEncoderParameters.from(encabezado, claims.build())).getTokenValue();
    }
}
