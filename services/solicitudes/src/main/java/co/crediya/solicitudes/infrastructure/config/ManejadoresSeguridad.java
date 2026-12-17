package co.crediya.solicitudes.infrastructure.config;

import co.crediya.solicitudes.infrastructure.adapter.in.web.ErrorRespuesta;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Respuestas JSON de Spring Security para los dos errores que ocurren ANTES de llegar a un controlador:
 * 401 (sin token, token inválido o vencido) y 403 (token válido pero rol insuficiente).
 *
 * <p>Por eso no las atrapa {@code ApiExceptionHandler}: el filtro de seguridad responde antes de que
 * exista un controlador. Sin estos manejadores Spring devolvería un cuerpo vacío o HTML. Equivalen a lo que
 * haría un {@code AuthGuard} de NestJS lanzando {@code UnauthorizedException}/{@code ForbiddenException}.
 */
@Component
class ManejadoresSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper json;

    ManejadoresSeguridad(JsonMapper json) {
        this.json = json;
    }

    /** 401 NO_AUTENTICADO: falta el token o no es válido. */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException excepcion) throws IOException {
        escribir(response, HttpStatus.UNAUTHORIZED,
                ErrorRespuesta.de("NO_AUTENTICADO", "Debe iniciar sesión con un token válido"));
    }

    /** 403 ACCESO_DENEGADO: autenticado, pero sin el rol requerido. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException excepcion) throws IOException {
        escribir(response, HttpStatus.FORBIDDEN,
                ErrorRespuesta.de("ACCESO_DENEGADO", "No tiene permiso para realizar esta operación"));
    }

    private void escribir(HttpServletResponse response, HttpStatus estado, ErrorRespuesta cuerpo) throws IOException {
        response.setStatus(estado.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), cuerpo);
    }
}
