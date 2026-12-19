package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.application.port.in.SimularCreditoUseCase;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP de la simulación pública (sin autenticación, con límite de peticiones por IP).
 *
 * <p>{@code @RestController} + {@code @RequestMapping} equivalen a {@code @Controller('api/simulaciones')} de
 * NestJS. El controlador solo traduce HTTP a objetos del dominio, llama al caso de uso y traduce la respuesta:
 * no contiene reglas de negocio.
 */
@RestController
@RequestMapping("/api/simulaciones")
class SimulacionController {

    private final SimularCreditoUseCase simularCredito;

    SimulacionController(SimularCreditoUseCase simularCredito) {
        this.simularCredito = simularCredito;
    }

    /** {@code @Valid} activa Bean Validation sobre los parámetros; si fallan, responde 400 DATOS_INVALIDOS. */
    @GetMapping
    SimulacionResponse simular(@Valid SimulacionConsulta consulta) {
        return SimulacionResponse.de(
                simularCredito.simular(new Dinero(consulta.monto()), new PlazoMeses(consulta.plazo())));
    }
}
