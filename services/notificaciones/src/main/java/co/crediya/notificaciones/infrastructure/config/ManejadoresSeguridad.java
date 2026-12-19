package co.crediya.notificaciones.infrastructure.config;

import co.crediya.notificaciones.infrastructure.adapter.in.web.ErrorRespuesta;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Respuestas JSON de Spring Security para los errores que ocurren ANTES de llegar a un controlador: 401 (sin token,
 * token inválido o vencido), 403 (token válido pero rol insuficiente) y 400 (dirección rechazada por el cortafuegos).
 *
 * <p>Por eso no las atrapa {@code ApiExceptionHandler}: el filtro de seguridad responde antes de que exista un
 * controlador. Sin estos manejadores Spring devolvería un cuerpo vacío o HTML. Equivalen a lo que haría un
 * {@code AuthGuard} de NestJS lanzando {@code UnauthorizedException}/{@code ForbiddenException}.
 */
@Component
class ManejadoresSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler, RequestRejectedHandler {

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

    /**
     * 400 DATOS_INVALIDOS: el cortafuegos de Spring Security ({@code StrictHttpFirewall}) rechazó la dirección, por
     * ejemplo por llevar {@code ;} (como {@code /api/notificaciones;x=1}) o un {@code ..} codificado.
     *
     * <p>Spring Security detecta por sí mismo un {@code RequestRejectedHandler} declarado como bean. Este escribe la
     * respuesta DIRECTAMENTE y no usa {@code response.sendError(400)}, que es lo que hace el manejador por defecto:
     * {@code sendError} hace que el contenedor (Tomcat) abra un segundo despacho interno hacia {@code /error}, el filtro
     * del token se salta ese tipo de despacho, la petición llega anónima a {@code denyAll()} y el cliente recibiría 401
     * aunque envíe un token válido. Así la respuesta es siempre 400 con el cuerpo de CrediYa.
     */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       RequestRejectedException excepcion) throws IOException {
        escribir(response, HttpStatus.BAD_REQUEST,
                ErrorRespuesta.de("DATOS_INVALIDOS", "La dirección de la petición no es válida"));
    }

    private void escribir(HttpServletResponse response, HttpStatus estado, ErrorRespuesta cuerpo) throws IOException {
        response.setStatus(estado.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), cuerpo);
    }
}
