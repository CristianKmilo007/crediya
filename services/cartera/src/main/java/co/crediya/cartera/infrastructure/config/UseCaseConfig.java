package co.crediya.cartera.infrastructure.config;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.EventosProcesadosPort;
import co.crediya.cartera.application.port.out.IdempotenciaPagoPort;
import co.crediya.cartera.application.port.out.MovimientoQueryPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.application.usecase.AplicarPagoService;
import co.crediya.cartera.application.usecase.DesembolsarCreditoService;
import co.crediya.cartera.application.usecase.ListarMisCreditosService;
import co.crediya.cartera.application.usecase.ListarMovimientosService;
import co.crediya.cartera.application.usecase.ObtenerCreditoService;
import co.crediya.cartera.application.usecase.PagarCuotaService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cableado de los casos de uso: aquí se decide qué implementación recibe cada puerto.
 *
 * <p>Las clases de {@code application.usecase} son Java plano, sin anotaciones de Spring (la capa de
 * aplicación no depende del framework, salvo {@code @Transactional}). Por eso se registran a mano con
 * {@code @Bean}. Es el equivalente a la lista {@code providers} de un módulo de NestJS:
 * {@code { provide: PagarCuotaUseCase, useFactory: (idem, aplicador) => new PagarCuotaService(...) }}.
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

    /** Caso de uso de desembolso: crea el crédito cuando llega {@code solicitud.aprobada} (lo invoca el oyente de RabbitMQ). */
    @Bean
    DesembolsarCreditoUseCase desembolsarCreditoUseCase(CreditoRepositoryPort repositorio,
                                                        EventosProcesadosPort eventosProcesados,
                                                        PublicadorEventosPort publicador, Clock reloj) {
        return new DesembolsarCreditoService(repositorio, eventosProcesados, publicador, reloj);
    }

    /** Caso de uso de consulta: los créditos del cliente autenticado, el más reciente primero. */
    @Bean
    ListarMisCreditosUseCase listarMisCreditosUseCase(CreditoRepositoryPort repositorio) {
        return new ListarMisCreditosService(repositorio);
    }

    /** Caso de uso de consulta: un crédito propio con su calendario (otro cliente recibe 404). */
    @Bean
    ObtenerCreditoUseCase obtenerCreditoUseCase(CreditoRepositoryPort repositorio) {
        return new ObtenerCreditoService(repositorio);
    }

    /** Caso de uso de consulta: historial de movimientos de un crédito propio, paginado por cursor (keyset). */
    @Bean
    ListarMovimientosUseCase listarMovimientosUseCase(CreditoRepositoryPort repositorio,
                                                      MovimientoQueryPort movimientos) {
        return new ListarMovimientosService(repositorio, movimientos);
    }

    /** La parte transaccional del pago; se registra aparte para que Spring la envuelva en su proxy transaccional. */
    @Bean
    AplicarPagoService aplicarPagoService(CreditoRepositoryPort repositorio, PublicadorEventosPort publicador,
                                          Clock reloj) {
        return new AplicarPagoService(repositorio, publicador, reloj);
    }

    /**
     * Caso de uso de pago: reserva la llave de idempotencia del cliente en Redis y delega la parte transaccional en
     * {@link AplicarPagoService}. Recibe el bean {@code AplicarPagoService} (el proxy transaccional), no una instancia propia.
     */
    @Bean
    PagarCuotaUseCase pagarCuotaUseCase(IdempotenciaPagoPort idempotencia, AplicarPagoService aplicador) {
        return new PagarCuotaService(idempotencia, aplicador);
    }
}
