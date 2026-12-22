package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase.Resumen;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas del reconciliador: los argumentos de la búsqueda (ventana, edad mínima y lote), la confirmación de cada
 * intento como tarea del sistema, el aislamiento de errores y el vencimiento. El repositorio es en memoria y el crédito
 * y la pasarela son dobles de Mockito.
 */
@ExtendWith(MockitoExtension.class)
class ReconciliarPagosEnLineaServiceTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    /** Lo máximo que se espera a que Openpay termine un pago que informa en marcha, desde que se creó el intento. */
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);
    private static final Duration EDAD_MINIMA = Duration.ofMinutes(2);
    private static final Duration VENTANA = Duration.ofHours(24);
    private static final int LOTE = 20;

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PublicadorEventosPort publicador;
    @Mock
    PasarelaPagosPort pasarela;

    private final RepositorioDeIntentosDePrueba intentos = new RepositorioDeIntentosDePrueba();
    private ReconciliarPagosEnLineaService servicio;

    @BeforeEach
    void preparar() {
        servicio = reconciliadorConLote(LOTE);
    }

    private ReconciliarPagosEnLineaService reconciliadorConLote(int lote) {
        AplicarResultadoCobroService aplicador = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        return new ReconciliarPagosEnLineaService(intentos, new ConfirmadorDeCobros(pasarela, aplicador, VIGENCIA),
                RELOJ, EDAD_MINIMA, VENTANA, lote);
    }

    private Credito credito() {
        Credito credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()),
                new ClienteId("CLI-001"), Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        return credito;
    }

    /** Un intento pendiente con cobro propio, creado hace {@code edad}; el cobro se llama {@code cobro}. */
    private IntentoPago pendiente(Credito credito, String cobro, Duration edad) {
        Instant creado = AHORA.minus(edad);
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), credito.clienteId(), 1, CUOTA,
                "openpay", creado);
        intento.registrarCobro(cobro, "https://pago/" + cobro, creado);
        intentos.guardar(intento);
        intentos.guardados = 0;
        return intento;
    }

    @Test
    @DisplayName("busca con la ventana, la edad mínima y el lote configurados, contados desde ahora")
    void argumentosDeLaBusqueda() {
        Resumen resumen = servicio.reconciliar();

        assertThat(intentos.ultimoDesde).isEqualTo(AHORA.minus(VENTANA));
        assertThat(intentos.ultimoHasta).isEqualTo(AHORA.minus(EDAD_MINIMA));
        assertThat(intentos.ultimoLimite).isEqualTo(LOTE);
        assertThat(resumen).isEqualTo(new Resumen(0, 0, 0));
    }

    @Test
    @DisplayName("un intento más joven que la edad mínima o más viejo que la ventana no se revisa")
    void fueraDeLaVentana() {
        Credito credito = credito();
        pendiente(credito, "joven", Duration.ofSeconds(30));
        pendiente(credito, "antiguo", VENTANA.plusMinutes(1));

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen.revisados()).isZero();
        verify(pasarela, never()).consultarCobro(any());
    }

    @Test
    @DisplayName("confirma cada intento como tarea del sistema: aprueba uno con el cliente del propio crédito y rechaza otro")
    void confirmaElLote() {
        Credito creditoA = credito();
        Credito creditoB = credito();
        IntentoPago aprobado = pendiente(creditoA, "trxA", Duration.ofMinutes(10));
        IntentoPago rechazado = pendiente(creditoB, "trxB", Duration.ofMinutes(5));
        when(pasarela.consultarCobro(aprobado.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        when(pasarela.consultarCobro(rechazado.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "Sin fondos"));
        when(creditos.buscarPorId(creditoA.id())).thenReturn(Optional.of(creditoA));

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(2, 2, 0));
        assertThat(aprobado.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(creditoA.cuotas().get(0).estaPagada()).isTrue();
        assertThat(rechazado.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(rechazado.motivo()).isEqualTo("Sin fondos");
        assertThat(creditoB.cuotasPagadas()).isZero();
        verify(publicador).publicar(any()); // un solo pago aplicado
    }

    @Test
    @DisplayName("un intento pendiente pasada la vigencia, que la pasarela aún reporta pendiente, vence")
    void vencimiento() {
        IntentoPago viejo = pendiente(credito(), "trxV", VIGENCIA.plusMinutes(5));
        IntentoPago joven = pendiente(credito(), "trxJ", Duration.ofMinutes(10));
        when(pasarela.consultarCobro(viejo.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        when(pasarela.consultarCobro(joven.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(2, 1, 0));
        assertThat(viejo.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(viejo.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
        assertThat(joven.estaPendiente()).isTrue();
    }

    @Test
    @DisplayName("un pago en marcha más viejo que la vigencia del intento, pero dentro de la del pago en curso, sigue pendiente y no cuenta como cambio")
    void enProcesoDentroDeLaVigencia() {
        IntentoPago enMarcha = pendiente(credito(), "trxE", VIGENCIA.plusMinutes(30));
        IntentoPago sinPagar = pendiente(credito(), "trxS", VIGENCIA.plusMinutes(30));
        when(pasarela.consultarCobro(enMarcha.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));
        when(pasarela.consultarCobro(sinPagar.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        Resumen resumen = servicio.reconciliar();

        // Solo el que nadie pagó vence; el pago en marcha lo termina la pasarela (completado, fallido o cancelado).
        assertThat(resumen).isEqualTo(new Resumen(2, 1, 0));
        assertThat(enMarcha.estaPendiente()).isTrue();
        assertThat(sinPagar.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
    }

    @Test
    @DisplayName("un pago en marcha más viejo que la vigencia del pago en curso se cierra como RECHAZADO y cuenta como cambio")
    void enProcesoVencidoSeCierra() {
        IntentoPago abandonado = pendiente(credito(), "trxA", VIGENCIA_EN_CURSO.plusMinutes(1));
        when(pasarela.consultarCobro(abandonado.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(1, 1, 0));
        assertThat(abandonado.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(abandonado.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO_VENCIDO);
    }

    @Test
    @DisplayName("el fallo de un intento (pasarela caída o error inesperado) no detiene a los demás")
    void aislamientoDeErrores() {
        IntentoPago caido = pendiente(credito(), "trx1", Duration.ofMinutes(30));
        IntentoPago roto = pendiente(credito(), "trx2", Duration.ofMinutes(20));
        IntentoPago sano = pendiente(credito(), "trx3", Duration.ofMinutes(10));
        when(pasarela.consultarCobro(caido.id())).thenThrow(new PasarelaNoDisponibleException());
        when(pasarela.consultarCobro(roto.id())).thenThrow(new IllegalStateException("error inesperado"));
        when(pasarela.consultarCobro(sano.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "Sin fondos"));

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(3, 1, 2));
        assertThat(caido.estaPendiente()).isTrue();
        assertThat(roto.estaPendiente()).isTrue();
        assertThat(sano.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
    }

    @Test
    @DisplayName("respeta el lote: revisa los más antiguos primero y deja el resto para la próxima pasada")
    void respetaElLote() {
        IntentoPago masAntiguo = pendiente(credito(), "trx1", Duration.ofMinutes(40));
        IntentoPago medio = pendiente(credito(), "trx2", Duration.ofMinutes(30));
        IntentoPago masNuevo = pendiente(credito(), "trx3", Duration.ofMinutes(20));
        when(pasarela.consultarCobro(masAntiguo.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "x"));
        when(pasarela.consultarCobro(medio.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "x"));

        Resumen resumen = reconciliadorConLote(2).reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(2, 2, 0));
        assertThat(intentos.ultimoLimite).isEqualTo(2);
        assertThat(masAntiguo.estaPendiente()).isFalse();
        assertThat(medio.estaPendiente()).isFalse();
        assertThat(masNuevo.estaPendiente()).isTrue();
    }

    @Test
    @DisplayName("un intento que otra confirmación ya cerró mientras tanto no cuenta como cambio")
    void yaCerradoPorOtro() {
        IntentoPago intento = pendiente(credito(), "trx1", Duration.ofMinutes(10));
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        intentos.alBloquear = () -> intento.aprobar(AHORA);

        Resumen resumen = servicio.reconciliar();

        assertThat(resumen).isEqualTo(new Resumen(1, 0, 0));
        verify(publicador, never()).publicar(any());
    }
}
