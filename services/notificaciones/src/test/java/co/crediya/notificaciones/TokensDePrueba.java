package co.crediya.notificaciones;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Ayuda de pruebas: emite tokens JWT firmados (HS256) con el secreto de pruebas, igual que lo haría el servicio de
 * solicitudes en producción. Notificaciones no tiene login, así que las pruebas fabrican sus propios tokens. También
 * fabrica tokens defectuosos (vencido, sin {@code exp}, firmado con otra clave, con {@code alg=none}) para probar
 * que se rechazan.
 */
public final class TokensDePrueba {

    private final String secreto;

    public TokensDePrueba(String secreto) {
        this.secreto = secreto;
    }

    /** Token válido de un cliente, con vigencia de una hora. */
    public String cliente(String clienteId) {
        return emitir(secreto, "cliente1", List.of("CLIENTE"), clienteId, Instant.now().plusSeconds(3600));
    }

    /** Token válido de un analista (rol sin acceso a notificaciones). */
    public String analista() {
        return emitir(secreto, "analista1", List.of("ANALISTA"), null, Instant.now().plusSeconds(3600));
    }

    /**
     * Emite un token con los claims indicados.
     *
     * @param expiraEn instante de expiración; nulo para omitir el claim {@code exp}
     * @param roles    claim {@code roles}; nulo para omitirlo
     */
    public static String emitir(String secreto, String usuario, List<String> roles, String clienteId,
                                Instant expiraEn) {
        // Un token vencido se emite "en el pasado": la fecha de emisión debe ser anterior a la de expiración.
        Instant emitidoEn = expiraEn != null && expiraEn.isBefore(Instant.now())
                ? expiraEn.minusSeconds(60) : Instant.now().minusSeconds(10);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().subject(usuario).issuedAt(emitidoEn);
        if (expiraEn != null) {
            claims.expiresAt(expiraEn);
        }
        if (roles != null) {
            claims.claim("roles", roles);
        }
        if (clienteId != null) {
            claims.claim("clienteId", clienteId);
        }
        var clave = new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        var codificador = new NimbusJwtEncoder(new ImmutableSecret<>(clave));
        return codificador.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    /** Un token sin firma ({@code alg=none}): jamás debe aceptarse. */
    public static String sinFirma() {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String cabecera = base64.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String cuerpo = base64.encodeToString(("{\"sub\":\"cliente1\",\"roles\":[\"CLIENTE\"],\"clienteId\":\"CLI-001\","
                + "\"exp\":" + (Instant.now().getEpochSecond() + 3600) + "}").getBytes(StandardCharsets.UTF_8));
        return cabecera + "." + cuerpo + ".";
    }
}
