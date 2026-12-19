package co.crediya.solicitudes.application.usecase;

import co.crediya.solicitudes.application.port.in.SimularCreditoUseCase;
import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Simulacion;

/**
 * Caso de uso: simular un crédito.
 *
 * <p>Es una clase Java común, sin anotaciones de Spring: la registra {@code UseCaseConfig} con un
 * {@code @Bean}. No es {@code final} porque otros casos de uso de este paquete usan {@code @Transactional},
 * que Spring implementa creando una subclase proxy.
 */
public class SimularCreditoService implements SimularCreditoUseCase {

    private final TasaVigentePort tasaVigente;

    public SimularCreditoService(TasaVigentePort tasaVigente) {
        this.tasaVigente = tasaVigente;
    }

    @Override
    public Simulacion simular(Dinero monto, PlazoMeses plazo) {
        return Simulacion.calcular(monto, plazo, tasaVigente.obtener());
    }
}
