package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP del pago de una cuota con una tarjeta guardada. El rol CLIENTE se exige en
 * {@code SecurityConfig} (reglas por URL), no aquí.
 *
 * <p>Es un controlador aparte de {@link CreditoController} para que ese no dependa de las tarjetas. Igual que él, la
 * identidad del cliente sale SIEMPRE del token ({@code clienteId}), nunca del cuerpo ni de la URL. Esta clase no registra
 * el cuerpo de la petición: lleva el identificador de la tarjeta y la sesión del dispositivo.
 */
@RestController
@RequestMapping("/api/creditos")
class PagoConTarjetaController {

    private final PagarConTarjetaUseCase pagarConTarjeta;

    PagoConTarjetaController(PagarConTarjetaUseCase pagarConTarjeta) {
        this.pagarConTarjeta = pagarConTarjeta;
    }

    /**
     * Paga la siguiente cuota con una tarjeta guardada del cliente, sin pasar por la página de pago. Responde igual que
     * {@code pago-en-linea}: el intento y su estado (APROBADO; PENDIENTE con la URL del 3D Secure, o sin URL y con un
     * motivo; o RECHAZADO con un motivo).
     */
    @PostMapping("/{id}/cuotas/{numero}/pago-con-tarjeta")
    PagoEnLineaResponse pagar(@AuthenticationPrincipal Jwt token, @PathVariable UUID id, @PathVariable int numero,
                              @Valid @RequestBody PagarConTarjetaRequest cuerpo) {
        return PagoEnLineaResponse.de(pagarConTarjeta.pagar(new CreditoId(id),
                new ClienteId(token.getClaimAsString("clienteId")), numero, cuerpo.tarjetaId(),
                cuerpo.deviceSessionId()));
    }
}
