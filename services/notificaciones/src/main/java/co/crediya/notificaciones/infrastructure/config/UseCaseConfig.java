package co.crediya.notificaciones.infrastructure.config;

import co.crediya.notificaciones.application.port.in.ListarMisNotificacionesUseCase;
import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase;
import co.crediya.notificaciones.application.port.out.EnviadorSms;
import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.application.usecase.ListarMisNotificacionesService;
import co.crediya.notificaciones.application.usecase.RegistrarNotificacionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cableado de los casos de uso: aquí se decide qué implementación recibe cada puerto.
 *
 * <p>Las clases de {@code application.usecase} son Java plano, sin anotaciones de Spring (la capa de aplicación no
 * depende del framework). Por eso se registran a mano con {@code @Bean}. Es el equivalente a la lista
 * {@code providers} de un módulo de NestJS:
 * {@code { provide: RegistrarNotificacionUseCase, useFactory: (repo, sms) => new RegistrarNotificacionService(repo, sms) }}.
 *
 * <p>Spring inyecta en cada método {@code @Bean} los beans que pide como parámetros (los adaptadores de infraestructura
 * que implementan los puertos de salida).
 */
@Configuration
class UseCaseConfig {

    /** Caso de uso de registro: lo invoca el oyente de RabbitMQ por cada evento recibido. */
    @Bean
    RegistrarNotificacionUseCase registrarNotificacionUseCase(NotificacionRepositoryPort repositorio, EnviadorSms sms) {
        return new RegistrarNotificacionService(repositorio, sms);
    }

    /** Caso de uso de consulta: las notificaciones más recientes del cliente autenticado. */
    @Bean
    ListarMisNotificacionesUseCase listarMisNotificacionesUseCase(NotificacionRepositoryPort repositorio) {
        return new ListarMisNotificacionesService(repositorio);
    }
}
