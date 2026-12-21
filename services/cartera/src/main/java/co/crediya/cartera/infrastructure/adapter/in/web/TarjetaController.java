package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.EliminarTarjetaUseCase;
import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.in.ListarTarjetasUseCase;
import co.crediya.cartera.domain.ClienteId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP de las tarjetas guardadas: el cliente las lista, guarda una a partir de un token de Openpay.js
 * y las borra. El rol CLIENTE se exige en {@code SecurityConfig} (reglas por URL), no aquí.
 *
 * <p>Igual que {@link CreditoController}, la identidad del cliente sale SIEMPRE del token ({@code clienteId}), nunca del
 * cuerpo ni de la URL: así un cliente solo ve y borra sus propias tarjetas. El número de la tarjeta nunca llega a este
 * servicio y esta clase no registra cuerpos, tokens ni sesiones de dispositivo.
 */
@RestController
@RequestMapping("/api/creditos/tarjetas")
class TarjetaController {

    private final GuardarTarjetaUseCase guardar;
    private final ListarTarjetasUseCase listar;
    private final EliminarTarjetaUseCase eliminar;

    TarjetaController(GuardarTarjetaUseCase guardar, ListarTarjetasUseCase listar, EliminarTarjetaUseCase eliminar) {
        this.guardar = guardar;
        this.listar = listar;
        this.eliminar = eliminar;
    }

    /** Las tarjetas guardadas del cliente. */
    @GetMapping
    List<TarjetaResponse> mias(@AuthenticationPrincipal Jwt token) {
        return listar.listar(cliente(token)).stream().map(TarjetaResponse::de).toList();
    }

    /**
     * Guarda la tarjeta que corresponde al token de Openpay.js. El nombre del cliente sale del claim {@code nombre} del
     * token y solo se usa para crear su cuenta en la pasarela la primera vez.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TarjetaResponse guardar(@AuthenticationPrincipal Jwt token, @Valid @RequestBody GuardarTarjetaRequest cuerpo) {
        return TarjetaResponse.de(guardar.guardar(cliente(token), token.getClaimAsString("nombre"),
                cuerpo.tokenId(), cuerpo.deviceSessionId()));
    }

    /** Borra una tarjeta del cliente; la de otro cliente responde 404. */
    @DeleteMapping("/{tarjetaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void borrar(@AuthenticationPrincipal Jwt token,
                @PathVariable @Pattern(regexp = "^[a-z0-9]{1,64}$",
                        message = "tarjetaId: debe tener de 1 a 64 letras minúsculas y números") String tarjetaId) {
        eliminar.eliminar(cliente(token), tarjetaId);
    }

    private static ClienteId cliente(Jwt token) {
        return new ClienteId(token.getClaimAsString("clienteId"));
    }
}
