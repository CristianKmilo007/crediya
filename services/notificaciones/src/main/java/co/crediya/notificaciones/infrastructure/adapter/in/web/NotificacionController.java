package co.crediya.notificaciones.infrastructure.adapter.in.web;

import co.crediya.notificaciones.application.port.in.ListarMisNotificacionesUseCase;
import co.crediya.notificaciones.domain.ClienteId;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP de notificaciones: el cliente consulta sus notificaciones. El rol CLIENTE se exige en
 * {@code SecurityConfig} (reglas por URL), no aquí.
 *
 * <p>La identidad del cliente sale SIEMPRE del token ({@code clienteId}), nunca de un parámetro ni de la URL: así un
 * cliente no puede ver las notificaciones de otro. Por eso el endpoint no recibe ningún parámetro.
 *
 * <p>{@code @AuthenticationPrincipal Jwt} inyecta el token ya validado; es parecido a leer {@code request.user} en un
 * guard de NestJS con Passport.
 */
@RestController
@RequestMapping("/api/notificaciones")
class NotificacionController {

    private final ListarMisNotificacionesUseCase listarMias;

    NotificacionController(ListarMisNotificacionesUseCase listarMias) {
        this.listarMias = listarMias;
    }

    /** Las 100 notificaciones más recientes del cliente, la más reciente primero (por el momento del hecho). */
    @GetMapping
    List<NotificacionResponse> mias(@AuthenticationPrincipal Jwt token) {
        ClienteId cliente = new ClienteId(token.getClaimAsString("clienteId"));
        return listarMias.listar(cliente).stream().map(NotificacionResponse::de).toList();
    }
}
