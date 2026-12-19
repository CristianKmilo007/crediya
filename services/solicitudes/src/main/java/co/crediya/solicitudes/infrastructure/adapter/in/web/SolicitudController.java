package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.ListarMisSolicitudesUseCase;
import co.crediya.solicitudes.application.port.in.ListarSolicitudesPorEstadoUseCase;
import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.SolicitudId;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP de las solicitudes: el cliente radica y consulta las suyas; el analista las
 * lista, aprueba o rechaza. Los roles se exigen en {@code SecurityConfig} (reglas por URL), no aquí.
 *
 * <p>La identidad del cliente sale SIEMPRE del token ({@code clienteId}), nunca del cuerpo ni de la URL:
 * así un cliente no puede radicar ni ver solicitudes a nombre de otro.
 *
 * <p>{@code @AuthenticationPrincipal Jwt} inyecta el token ya validado; es parecido a leer
 * {@code request.user} en un guard de NestJS con Passport.
 */
@RestController
@RequestMapping("/api/solicitudes")
class SolicitudController {

    private final RadicarSolicitudUseCase radicar;
    private final ListarMisSolicitudesUseCase listarMias;
    private final ListarSolicitudesPorEstadoUseCase listarPorEstado;
    private final AprobarSolicitudUseCase aprobar;
    private final RechazarSolicitudUseCase rechazar;

    SolicitudController(RadicarSolicitudUseCase radicar, ListarMisSolicitudesUseCase listarMias,
                        ListarSolicitudesPorEstadoUseCase listarPorEstado, AprobarSolicitudUseCase aprobar,
                        RechazarSolicitudUseCase rechazar) {
        this.radicar = radicar;
        this.listarMias = listarMias;
        this.listarPorEstado = listarPorEstado;
        this.aprobar = aprobar;
        this.rechazar = rechazar;
    }

    /** Rol CLIENTE: radica una solicitud nueva. Responde 201. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SolicitudResponse radicar(@AuthenticationPrincipal Jwt token, @Valid @RequestBody SolicitudRequest request) {
        return SolicitudResponse.de(radicar.radicar(
                new ClienteId(token.getClaimAsString("clienteId")),
                new Dinero(request.monto()),
                new PlazoMeses(request.plazoMeses()),
                new Dinero(request.ingresosMensuales())));
    }

    /** Rol CLIENTE: sus solicitudes, la más reciente primero. */
    @GetMapping("/mias")
    List<SolicitudResponse> mias(@AuthenticationPrincipal Jwt token) {
        return listarMias.listar(new ClienteId(token.getClaimAsString("clienteId")))
                .stream().map(SolicitudResponse::de).toList();
    }

    /** Rol ANALISTA: solicitudes por estado (por defecto PENDIENTE), la más antigua primero. */
    @GetMapping
    List<SolicitudResponse> porEstado(@RequestParam(defaultValue = "PENDIENTE") EstadoSolicitud estado) {
        return listarPorEstado.listar(estado).stream().map(SolicitudResponse::de).toList();
    }

    /** Rol ANALISTA: aprueba una solicitud pendiente. */
    @PostMapping("/{id}/aprobacion")
    SolicitudResponse aprobar(@PathVariable UUID id) {
        return SolicitudResponse.de(aprobar.aprobar(new SolicitudId(id)));
    }

    /** Rol ANALISTA: rechaza una solicitud pendiente con un motivo. */
    @PostMapping("/{id}/rechazo")
    SolicitudResponse rechazar(@PathVariable UUID id, @Valid @RequestBody RechazoRequest request) {
        return SolicitudResponse.de(rechazar.rechazar(new SolicitudId(id), request.motivo()));
    }
}
