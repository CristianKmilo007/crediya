package co.crediya.cartera.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Seguridad HTTP: servidor de recursos OAuth2 sin estado que valida tokens JWT "Bearer". Cartera no tiene login.
 *
 * <p>Equivale a los guards globales de NestJS ({@code JwtAuthGuard} + {@code RolesGuard}), pero aquí se
 * declaran todas las reglas por URL en un único lugar, de modo que sea fácil ver quién puede hacer qué.
 *
 * <ul>
 *   <li><b>Sin estado:</b> no hay sesión ni cookies; cada petición trae su token.</li>
 *   <li><b>CSRF desactivado:</b> el ataque CSRF aprovecha cookies que el navegador envía solo. Como la API
 *       usa un encabezado {@code Authorization} que el navegador no agrega por su cuenta, no aplica.</li>
 *   <li><b>Sin CORS:</b> el frontend siempre llama al mismo origen a través de un proxy (servidor de
 *       desarrollo de Angular o nginx), así que el navegador nunca hace peticiones entre orígenes.</li>
 *   <li><b>Roles:</b> el claim {@code roles} del token se convierte en autoridades {@code ROLE_CLIENTE}.</li>
 *   <li><b>Lista cerrada:</b> la última regla es {@code denyAll()}: toda ruta que no esté listada arriba se
 *       rechaza, así un endpoint nuevo nunca queda abierto por olvido.</li>
 * </ul>
 */
@Configuration
class SecurityConfig {

    @Bean
    SecurityFilterChain cadenaDeFiltros(HttpSecurity http, JwtDecoder decodificador,
                                        ManejadoresSeguridad manejadores) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(reglas -> reglas
                        // Públicos: sondas de salud de Kubernetes.
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Cliente: sus créditos, calendario, movimientos y pagos. El dueño se comprueba en el caso de uso.
                        .requestMatchers("/api/creditos", "/api/creditos/**").hasRole("CLIENTE")
                        // Todo lo demás se deniega.
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.decoder(decodificador).jwtAuthenticationConverter(convertidorDeRoles()))
                        .authenticationEntryPoint(manejadores)
                        .accessDeniedHandler(manejadores))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(manejadores)
                        .accessDeniedHandler(manejadores));
        return http.build();
    }

    /** Lee el claim "roles" del JWT y le antepone "ROLE_" (la convención de Spring para hasRole). */
    private JwtAuthenticationConverter convertidorDeRoles() {
        JwtGrantedAuthoritiesConverter autoridades = new JwtGrantedAuthoritiesConverter();
        autoridades.setAuthoritiesClaimName("roles");
        autoridades.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
        convertidor.setJwtGrantedAuthoritiesConverter(autoridades);
        return convertidor;
    }
}
