package co.crediya.solicitudes.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Seguridad HTTP: servidor de recursos OAuth2 sin estado que valida tokens JWT "Bearer".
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
 *   <li><b>Roles:</b> el claim {@code roles} del token se convierte en autoridades {@code ROLE_CLIENTE} /
 *       {@code ROLE_ANALISTA}.</li>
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
                        // Públicos: login, simulación y sondas de salud de Kubernetes.
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/simulaciones").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Cliente: radicar y ver sus solicitudes.
                        .requestMatchers(HttpMethod.POST, "/api/solicitudes").hasRole("CLIENTE")
                        .requestMatchers(HttpMethod.GET, "/api/solicitudes/mias").hasRole("CLIENTE")
                        // Analista: bandeja, aprobación y rechazo.
                        .requestMatchers(HttpMethod.GET, "/api/solicitudes").hasRole("ANALISTA")
                        .requestMatchers(HttpMethod.POST, "/api/solicitudes/*/aprobacion").hasRole("ANALISTA")
                        .requestMatchers(HttpMethod.POST, "/api/solicitudes/*/rechazo").hasRole("ANALISTA")
                        // Todo lo demás exige al menos un token válido.
                        .anyRequest().authenticated())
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

    /** BCrypt: hash lento con sal, el estándar para guardar claves. Lo usa el directorio de usuarios de la demo. */
    @Bean
    PasswordEncoder codificadorDeClaves() {
        return new BCryptPasswordEncoder();
    }
}
