package co.crediya.solicitudes.infrastructure.config;

import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.ListarMisSolicitudesUseCase;
import co.crediya.solicitudes.application.port.in.ListarSolicitudesPorEstadoUseCase;
import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.SimularCreditoUseCase;
import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.application.usecase.AprobarSolicitudService;
import co.crediya.solicitudes.application.usecase.ListarMisSolicitudesService;
import co.crediya.solicitudes.application.usecase.ListarSolicitudesPorEstadoService;
import co.crediya.solicitudes.application.usecase.RadicarSolicitudService;
import co.crediya.solicitudes.application.usecase.RechazarSolicitudService;
import co.crediya.solicitudes.application.usecase.SimularCreditoService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cableado de los casos de uso: aquí se decide qué implementación recibe cada puerto.
 *
 * <p>Las clases de {@code application.usecase} son Java plano, sin anotaciones de Spring (la capa de
 * aplicación no depende del framework, salvo {@code @Transactional}). Por eso se registran a mano con
 * {@code @Bean}. Es el equivalente a la lista {@code providers} de un módulo de NestJS:
 * {@code { provide: AprobarSolicitudUseCase, useFactory: (repo, pub, clock) => new AprobarSolicitudService(...) }}.
 *
 * <p>Spring inyecta en cada método {@code @Bean} los beans que pide como parámetros (los adaptadores
 * de infraestructura que implementan los puertos de salida).
 */
@Configuration
class UseCaseConfig {

    /** Reloj del sistema en UTC. Los casos de uso lo reciben para poder fijar la hora en las pruebas. */
    @Bean
    Clock reloj() {
        return Clock.systemUTC();
    }

    @Bean
    SimularCreditoUseCase simularCreditoUseCase(TasaVigentePort tasaVigente) {
        return new SimularCreditoService(tasaVigente);
    }

    @Bean
    RadicarSolicitudUseCase radicarSolicitudUseCase(SolicitudRepositoryPort repositorio,
                                                    TasaVigentePort tasaVigente, Clock reloj) {
        return new RadicarSolicitudService(repositorio, tasaVigente, reloj);
    }

    @Bean
    ListarMisSolicitudesUseCase listarMisSolicitudesUseCase(SolicitudRepositoryPort repositorio) {
        return new ListarMisSolicitudesService(repositorio);
    }

    @Bean
    ListarSolicitudesPorEstadoUseCase listarSolicitudesPorEstadoUseCase(SolicitudRepositoryPort repositorio) {
        return new ListarSolicitudesPorEstadoService(repositorio);
    }

    @Bean
    AprobarSolicitudUseCase aprobarSolicitudUseCase(SolicitudRepositoryPort repositorio,
                                                    PublicadorEventosPort publicador, Clock reloj) {
        return new AprobarSolicitudService(repositorio, publicador, reloj);
    }

    @Bean
    RechazarSolicitudUseCase rechazarSolicitudUseCase(SolicitudRepositoryPort repositorio,
                                                      PublicadorEventosPort publicador, Clock reloj) {
        return new RechazarSolicitudService(repositorio, publicador, reloj);
    }
}
