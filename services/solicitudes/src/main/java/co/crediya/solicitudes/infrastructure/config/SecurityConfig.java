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
 *   <li><b>Lista cerrada:</b> la última regla es {@code denyAll()}: toda ruta que no esté listada arriba se
 *       rechaza (401 sin token, 403 con token) sin llegar al controlador. Un método que ninguna regla menciona
 *       (por ejemplo un DELETE o un HEAD sobre {@code /api/solicitudes}) también se rechaza.</li>
 * </ul>
 */
@Configuration
class SecurityConfig {

    /**
     * Define la cadena de filtros de Spring Security: qué rutas son públicas, qué rol necesita cada una, cómo se
     * valida el token JWT y cómo se responden los errores 401 y 403. Es el equivalente a registrar los guards globales
     * de NestJS en {@code main.ts}. Las reglas se evalúan en orden y gana la primera que coincide.
     */
    @Bean
    SecurityFilterChain cadenaDeFiltros(HttpSecurity http, JwtDecoder decodificador,
                                        ManejadoresSeguridad manejadores) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(reglas -> reglas
                        // Públicos: login, simulación y sondas de salud de Kubernetes. Se listan solo por ruta (sin
                        // método) para que, por ejemplo, un GET a /api/auth/login llegue a Spring MVC y responda
                        // 405 METODO_NO_PERMITIDO en lugar de ser rechazado por seguridad.
                        .requestMatchers("/api/auth/login", "/api/simulaciones").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Dos acciones distintas comparten la ruta /api/solicitudes, así que aquí sí se distingue
                        // el método: el cliente radica (POST) y el analista consulta la bandeja (GET).
                        // Ojo: una regla con HttpMethod.GET NO cubre HEAD, y Spring MVC atiende un HEAD con el
                        // método del GET. Por eso no puede existir una regla más amplia debajo que admita a otros
                        // roles: un HEAD de un cliente caería en ella y ejecutaría la consulta del analista.
                        .requestMatchers(HttpMethod.POST, "/api/solicitudes").hasRole("CLIENTE")
                        .requestMatchers(HttpMethod.GET, "/api/solicitudes").hasRole("ANALISTA")
                        // Cliente: ver sus solicitudes.
                        .requestMatchers("/api/solicitudes/mias").hasRole("CLIENTE")
                        // Analista: aprobación y rechazo.
                        .requestMatchers("/api/solicitudes/*/aprobacion", "/api/solicitudes/*/rechazo")
                                .hasRole("ANALISTA")
                        // Lista cerrada (denegar por defecto): todo lo que no esté permitido arriba se deniega
                        // (401 sin token, 403 con token), sin llegar al controlador. No hay una regla general
                        // "/api/solicitudes/**" para ambos roles: abriría en silencio cualquier endpoint futuro
                        // y cualquier método que las reglas de arriba no mencionan (como HEAD). Un endpoint nuevo
                        // debe declarar aquí su propia regla, con su rol y, si hace falta, su método.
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

    /** BCrypt: hash lento con sal, el estándar para guardar claves. Lo usa el directorio de usuarios de la demo. */
    @Bean
    PasswordEncoder codificadorDeClaves() {
        return new BCryptPasswordEncoder();
    }
}
