package co.crediya.cartera.infrastructure.config;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.in.EliminarTarjetaUseCase;
import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.in.ListarTarjetasUseCase;
import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.EventosProcesadosPort;
import co.crediya.cartera.application.port.out.IdempotenciaPagoPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.MovimientoQueryPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.application.usecase.AplicarPagoService;
import co.crediya.cartera.application.usecase.AplicarResultadoCobroService;
import co.crediya.cartera.application.usecase.ConfirmadorDeCobros;
import co.crediya.cartera.application.usecase.ConfirmarPagoEnLineaDeshabilitadoService;
import co.crediya.cartera.application.usecase.ConfirmarPagoEnLineaService;
import co.crediya.cartera.application.usecase.DesembolsarCreditoService;
import co.crediya.cartera.application.usecase.EliminarTarjetaService;
import co.crediya.cartera.application.usecase.GuardarTarjetaService;
import co.crediya.cartera.application.usecase.IniciarPagoEnLineaService;
import co.crediya.cartera.application.usecase.ListarMisCreditosService;
import co.crediya.cartera.application.usecase.ListarMovimientosService;
import co.crediya.cartera.application.usecase.ListarTarjetasService;
import co.crediya.cartera.application.usecase.ObtenerCreditoService;
import co.crediya.cartera.application.usecase.PagarConTarjetaService;
import co.crediya.cartera.application.usecase.PagarCuotaService;
import co.crediya.cartera.application.usecase.PagoEnLineaDeshabilitadoService;
import co.crediya.cartera.application.usecase.PagoSimuladoDeshabilitadoService;
import co.crediya.cartera.application.usecase.ReconciliarPagosEnLineaService;
import co.crediya.cartera.application.usecase.TarjetasDeshabilitadoService;
import co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayProperties;
import co.crediya.cartera.infrastructure.config.PagosProperties.TipoPasarela;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
     * Caso de uso de pago simulado: reserva la llave de idempotencia del cliente en Redis y delega la parte
     * transaccional en {@link AplicarPagoService}. Recibe el bean {@code AplicarPagoService} (el proxy transaccional),
     * no una instancia propia.
     *
     * <p>Solo está activo con {@code PAGOS_PASARELA=simulada}. Con {@code openpay} se registra un caso de uso que
     * rechaza todo con 409 PAGO_SIMULADO_DESHABILITADO, para que nadie marque cuotas como pagadas sin pasar por la
     * pasarela.
     */
    @Bean
    PagarCuotaUseCase pagarCuotaUseCase(PagosProperties pagos, IdempotenciaPagoPort idempotencia,
                                        AplicarPagoService aplicador) {
        if (pagos.pasarela() == TipoPasarela.OPENPAY) {
            return new PagoSimuladoDeshabilitadoService();
        }
        return new PagarCuotaService(idempotencia, aplicador);
    }

    /**
     * La parte transaccional de la confirmación de un pago en línea: aplica a un intento lo que la pasarela dijo del
     * cobro. Es un bean aparte para que Spring lo envuelva en su proxy transaccional (la consulta a la pasarela, que no
     * debe estar dentro de una transacción, la hace {@link ConfirmadorDeCobros} antes de llamarlo).
     *
     * <p>Solo existe con {@code PAGOS_PASARELA=openpay}, igual que todo lo que depende de la pasarela.
     */
    @Bean
    @ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
    AplicarResultadoCobroService aplicarResultadoCobroService(PagosProperties pagos,
                                                              IntentoPagoRepositoryPort intentos,
                                                              CreditoRepositoryPort creditos,
                                                              AplicarPagoService aplicador, Clock reloj) {
        return new AplicarResultadoCobroService(intentos, creditos, aplicador, reloj, pagos.vigenciaPagoEnCurso());
    }

    /**
     * Consulta un cobro a la pasarela y aplica el resultado. Lo comparten la página de retorno, el inicio de un pago
     * nuevo y el reconciliador. Recibe el bean {@code AplicarResultadoCobroService} (el proxy transaccional).
     */
    @Bean
    @ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
    ConfirmadorDeCobros confirmadorDeCobros(PagosProperties pagos, PasarelaPagosPort pasarela,
                                            AplicarResultadoCobroService aplicador) {
        return new ConfirmadorDeCobros(pasarela, aplicador, pagos.vigenciaIntento());
    }

    /**
     * Caso de uso de pago en línea. Solo hay una pasarela (el bean {@link PasarelaPagosPort}) con
     * {@code PAGOS_PASARELA=openpay}; con {@code simulada} el bean no existe y se registra un caso de uso que
     * rechaza todo con 409 PAGO_EN_LINEA_DESHABILITADO. Por eso la pasarela y el confirmador se piden con
     * {@link ObjectProvider}: no debe fallar el arranque cuando faltan.
     */
    @Bean
    IniciarPagoEnLineaUseCase iniciarPagoEnLineaUseCase(PagosProperties pagos, CreditoRepositoryPort creditos,
                                                        IntentoPagoRepositoryPort intentos,
                                                        ObjectProvider<PasarelaPagosPort> pasarela,
                                                        ObjectProvider<ConfirmadorDeCobros> confirmador, Clock reloj) {
        if (pagos.pasarela() != TipoPasarela.OPENPAY) {
            return new PagoEnLineaDeshabilitadoService();
        }
        return new IniciarPagoEnLineaService(creditos, intentos, pasarela.getObject(), reloj, confirmador.getObject(),
                pagos.urlRetorno(), pagos.esperaIntentoSinCobro(), pagos.vigenciaIntento());
    }

    /**
     * Caso de uso de confirmación del pago en línea (la página de retorno). Con {@code simulada} rechaza todo con 409
     * PAGO_EN_LINEA_DESHABILITADO.
     */
    @Bean
    ConfirmarPagoEnLineaUseCase confirmarPagoEnLineaUseCase(PagosProperties pagos, IntentoPagoRepositoryPort intentos,
                                                            ObjectProvider<ConfirmadorDeCobros> confirmador) {
        if (pagos.pasarela() != TipoPasarela.OPENPAY) {
            return new ConfirmarPagoEnLineaDeshabilitadoService();
        }
        return new ConfirmarPagoEnLineaService(intentos, confirmador.getObject());
    }

    /**
     * Caso de uso del reconciliador: confirma los pagos pendientes a los que el cliente no volvió. Solo existe con
     * {@code openpay}; lo invoca el componente programado {@code ReconciliadorDePagos}.
     */
    @Bean
    @ConditionalOnProperty(prefix = "crediya.pagos", name = "pasarela", havingValue = "openpay")
    ReconciliarPagosEnLineaUseCase reconciliarPagosEnLineaUseCase(PagosProperties pagos,
                                                                  IntentoPagoRepositoryPort intentos,
                                                                  ConfirmadorDeCobros confirmador, Clock reloj) {
        PagosProperties.Reconciliacion ajustes = pagos.reconciliacion();
        return new ReconciliarPagosEnLineaService(intentos, confirmador, reloj, ajustes.edadMinima(),
                ajustes.ventana(), ajustes.lote());
    }

    /**
     * Si guardar tarjetas está disponible y con qué datos públicos se configura Openpay.js: solo con {@code openpay} y
     * {@code OPENPAY_PUBLIC_KEY}. Lo usan los tres casos de uso de tarjetas y el endpoint de la pasarela.
     */
    @Bean
    TarjetasConfiguracion tarjetasConfiguracion(PagosProperties pagos, OpenpayProperties openpay) {
        return TarjetasConfiguracion.de(pagos, openpay);
    }

    /**
     * Casos de uso de tarjetas. El adaptador de Openpay existe con {@code openpay} (sin importar la llave pública), por
     * eso se pide con {@link ObjectProvider}; cuando las tarjetas no están disponibles se registra un único caso de uso
     * que rechaza todo con 409 TARJETAS_NO_DISPONIBLES.
     */
    @Bean
    GuardarTarjetaUseCase guardarTarjetaUseCase(TarjetasConfiguracion tarjetas,
                                                ClientePasarelaRepositoryPort clientes,
                                                ObjectProvider<TarjetasPasarelaPort> pasarela, Clock reloj) {
        if (!tarjetas.disponible()) {
            return TarjetasDeshabilitadoService.guardar();
        }
        return new GuardarTarjetaService(clientes, pasarela.getObject(), reloj);
    }

    /** Caso de uso: listar las tarjetas del cliente (ver {@link #guardarTarjetaUseCase}). */
    @Bean
    ListarTarjetasUseCase listarTarjetasUseCase(TarjetasConfiguracion tarjetas,
                                                ClientePasarelaRepositoryPort clientes,
                                                ObjectProvider<TarjetasPasarelaPort> pasarela, Clock reloj) {
        if (!tarjetas.disponible()) {
            return TarjetasDeshabilitadoService.listar();
        }
        return new ListarTarjetasService(clientes, pasarela.getObject(), reloj);
    }

    /** Caso de uso: borrar una tarjeta del cliente (ver {@link #guardarTarjetaUseCase}). */
    @Bean
    EliminarTarjetaUseCase eliminarTarjetaUseCase(TarjetasConfiguracion tarjetas,
                                                  ClientePasarelaRepositoryPort clientes,
                                                  ObjectProvider<TarjetasPasarelaPort> pasarela, Clock reloj) {
        if (!tarjetas.disponible()) {
            return TarjetasDeshabilitadoService.eliminar();
        }
        return new EliminarTarjetaService(clientes, pasarela.getObject(), reloj);
    }

    /**
     * Caso de uso: pagar una cuota con una tarjeta guardada (ver {@link #guardarTarjetaUseCase}). Reutiliza el
     * confirmador y la aplicación del resultado del pago por la página, por eso comparte con él la confirmación, el
     * reconciliador y la aplicación idempotente del pago.
     */
    @Bean
    PagarConTarjetaUseCase pagarConTarjetaUseCase(TarjetasConfiguracion tarjetas, PagosProperties pagos,
                                                  CreditoRepositoryPort creditos, IntentoPagoRepositoryPort intentos,
                                                  ClientePasarelaRepositoryPort clientes,
                                                  ObjectProvider<TarjetasPasarelaPort> pasarela,
                                                  ObjectProvider<ConfirmadorDeCobros> confirmador,
                                                  ObjectProvider<AplicarResultadoCobroService> aplicador, Clock reloj) {
        if (!tarjetas.disponible()) {
            return TarjetasDeshabilitadoService.pagar();
        }
        return new PagarConTarjetaService(creditos, intentos, clientes, pasarela.getObject(), confirmador.getObject(),
                aplicador.getObject(), reloj, pagos.urlRetorno(), pagos.esperaIntentoSinCobro(),
                pagos.vigenciaIntento());
    }
}
