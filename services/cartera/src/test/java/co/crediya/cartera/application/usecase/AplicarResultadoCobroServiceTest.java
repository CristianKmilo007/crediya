package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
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
 * Pruebas de la parte transaccional de la confirmación: qué se hace con cada resultado de la pasarela. El repositorio de
 * intentos es en memoria, el crédito y el publicador son dobles de Mockito, y el pago se aplica de verdad con
 * {@link AplicarPagoService} (sin Spring, la anotación de transacción no hace nada: aquí se prueba la lógica, no la
 * transacción, que cubre la prueba de integración).
 */
@ExtendWith(MockitoExtension.class)
class AplicarResultadoCobroServiceTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    /** Lo máximo que se espera a que Openpay termine un pago que informa en marcha, desde que se creó el intento. */
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);
    private static final String COBRO = "trx1";

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PublicadorEventosPort publicador;

    private final RepositorioDeIntentosDePrueba intentos = new RepositorioDeIntentosDePrueba();
    private AplicarResultadoCobroService servicio;
    private Credito credito;

    @BeforeEach
    void preparar() {
        servicio = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
    }

    /** Un intento pendiente de la cuota 1 con el cobro {@code trx1}, creado hace {@code edad}. */
    private IntentoPago pendiente(Duration edad) {
        Instant creado = AHORA.minus(edad);
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                creado);
        intento.registrarCobro(COBRO, "https://pago/" + COBRO, creado);
        intentos.guardar(intento);
        intentos.guardados = 0;
        return intento;
    }

    private void creditoDisponible() {
        when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
    }

    private static ResultadoCobro resultado(EstadoCobro estado, String motivo) {
        return new ResultadoCobro(estado, motivo);
    }

    @Test
    @DisplayName("cobro completado: aplica el pago a la cuota, deja pago.aplicado y aprueba el intento sin URL de pago")
    void aprobado() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        creditoDisponible();

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.APROBADO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(confirmado.pago().motivo()).isNull();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(creditos).guardar(credito);
        verify(publicador).publicar(any());
        assertThat(intentos.bloqueos).isEqualTo(1);
        assertThat(intentos.guardados).isEqualTo(1);
    }

    @Test
    @DisplayName("cobro completado con la cuota ya pagada: no la aplica de nuevo, aprueba con la nota de reembolso manual")
    void cuotaYaPagada() {
        credito.aplicarPago(1, AHORA.minusSeconds(30));
        credito.extraerEventos();
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        creditoDisponible();

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.APROBADO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_CUOTA_YA_PAGADA);
        assertThat(intento.motivo()).contains("reembolso manual");
        // No se aplicó otro pago: ni se guardó el crédito ni se publicó un evento.
        verify(creditos, never()).guardar(any());
        verifyNoInteractions(publicador);
        assertThat(credito.cuotasPagadas()).isEqualTo(1);
    }

    @Test
    @DisplayName("cobro completado con el crédito ya pagado por completo: también es la cuota ya pagada, sin error")
    void creditoYaPagado() {
        for (int cuota = 1; cuota <= 12; cuota++) {
            credito.aplicarPago(cuota, AHORA.minusSeconds(60));
        }
        credito.extraerEventos();
        assertThat(credito.estado()).isEqualTo(EstadoCredito.PAGADO);
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        creditoDisponible();

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.APROBADO, null), VIGENCIA);

        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_CUOTA_YA_PAGADA);
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("cobro rechazado: el intento queda RECHAZADO con la razón de la pasarela y la cuota sigue sin pagar")
    void rechazado() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO,
                resultado(EstadoCobro.RECHAZADO, "Fondos insuficientes"), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo("Fondos insuficientes");
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(credito.cuotasPagadas()).isZero();
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("cobro rechazado sin razón: el intento queda RECHAZADO con un motivo genérico")
    void rechazadoSinMotivo() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.RECHAZADO, " "), VIGENCIA);

        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_RECHAZADO);
    }

    @Test
    @DisplayName("cobro pendiente y dentro de la vigencia: no cambia nada y conserva la URL de pago")
    void pendienteVigente() {
        IntentoPago intento = pendiente(Duration.ofMinutes(10));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.PENDIENTE, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isEqualTo("https://pago/" + COBRO);
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("cobro pendiente justo en el límite de la vigencia: todavía vale")
    void pendienteEnElLimite() {
        IntentoPago intento = pendiente(VIGENCIA);

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.PENDIENTE, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(intento.estaPendiente()).isTrue();
    }

    @Test
    @DisplayName("cobro pendiente más viejo que la vigencia: el intento vence (RECHAZADO) con el motivo de vencimiento")
    void pendienteVencido() {
        IntentoPago intento = pendiente(VIGENCIA.plusSeconds(1));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.PENDIENTE, null), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
        assertThat(confirmado.pago().urlPago()).isNull();
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("sin pago todavía pero con un intento fallido: sigue PENDIENTE con la URL y el motivo del último fallo, sin guardar")
    void pendienteConMotivoDelUltimoFallo() {
        IntentoPago intento = pendiente(Duration.ofMinutes(10));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO,
                resultado(EstadoCobro.PENDIENTE, "Fondos insuficientes"), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isEqualTo("https://pago/" + COBRO);
        assertThat(confirmado.pago().motivo()).isEqualTo("Fondos insuficientes");
        // El motivo es solo para la respuesta: el intento en la base de datos no cambia.
        assertThat(intento.motivo()).isNull();
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("sin pago todavía, con un fallo y pasada la vigencia: el intento vence (RECHAZADO) como cualquier pendiente")
    void pendienteConFalloPeroVencido() {
        IntentoPago intento = pendiente(VIGENCIA.plusSeconds(1));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO,
                resultado(EstadoCobro.PENDIENTE, "Fondos insuficientes"), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
    }

    @Test
    @DisplayName("pago en marcha sin plazo (PSE o tarjeta): PENDIENTE sin URL y con el motivo genérico, sin guardar")
    void enProcesoSinPlazo() {
        IntentoPago intento = pendiente(Duration.ofMinutes(10));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.EN_PROCESO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(confirmado.pago().motivo())
                .isEqualTo("Tiene un pago en curso. Espere unos minutos a que se confirme y vuelva a consultar.");
        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intentos.guardados).isZero();
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("pago en efectivo en marcha con plazo vigente: el motivo dice hasta cuándo pagar, en hora de Bogotá")
    void enProcesoConPlazoDeEfectivo() {
        IntentoPago intento = pendiente(Duration.ofMinutes(10));
        // 20:04 UTC es 15:04 en Bogotá (UTC-5).
        ResultadoCobro enTienda = new ResultadoCobro(EstadoCobro.EN_PROCESO, null, Instant.parse("2026-12-22T20:04:00Z"));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, enTienda, VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(confirmado.pago().motivo()).isEqualTo(
                "Tiene un pago en efectivo en curso. Puede pagarlo en una tienda hasta el 22 de diciembre a las 3:04 p. m.");
    }

    @Test
    @DisplayName("el plazo en efectivo de la mañana usa «a. m.» y hora sin cero a la izquierda")
    void plazoDeEfectivoPorLaManana() {
        // 14:09 UTC del 3 de enero es 09:09 en Bogotá.
        String motivo = AplicarResultadoCobroService.motivoEnProceso(new ResultadoCobro(EstadoCobro.EN_PROCESO, null,
                Instant.parse("2027-01-03T14:09:00Z")), AHORA);

        assertThat(motivo).endsWith("hasta el 3 de enero a las 9:09 a. m.");
    }

    @Test
    @DisplayName("pago en efectivo en marcha con el plazo ya vencido: se usa el motivo genérico")
    void enProcesoConPlazoVencido() {
        ResultadoCobro vencido = new ResultadoCobro(EstadoCobro.EN_PROCESO, null, AHORA.minusSeconds(1));

        assertThat(AplicarResultadoCobroService.motivoEnProceso(vencido, AHORA))
                .isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO);
    }

    @Test
    @DisplayName("un pago en marcha justo en el límite de la vigencia del pago en curso sigue PENDIENTE, sin guardar")
    void enProcesoEnElLimiteSigueVigente() {
        IntentoPago intento = pendiente(VIGENCIA_EN_CURSO);

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.EN_PROCESO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intento.motivo()).isNull();
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("un pago en marcha más viejo que la vigencia del pago en curso se cierra como RECHAZADO con su propio motivo")
    void enProcesoVencidoSeCierra() {
        IntentoPago intento = pendiente(VIGENCIA_EN_CURSO.plusSeconds(1));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.EN_PROCESO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO_VENCIDO);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(intentos.guardados).isEqualTo(1);
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("un cobro en efectivo en marcha con el intento ya vencido por edad también se cierra, aunque el plazo siga vigente")
    void enProcesoEnEfectivoVencidoSeCierra() {
        IntentoPago intento = pendiente(VIGENCIA_EN_CURSO.plusMinutes(5));
        ResultadoCobro enTienda = new ResultadoCobro(EstadoCobro.EN_PROCESO, null, AHORA.plusSeconds(60));

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, enTienda, VIGENCIA);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO_VENCIDO);
    }

    @Test
    @DisplayName("segunda comprobación: si otra confirmación ya aprobó el intento mientras se consultaba, no se aplica de nuevo")
    void otraConfirmacionGanoLaCarrera() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        intentos.alBloquear = () -> intento.aprobar(AHORA);

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.APROBADO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        verifyNoInteractions(creditos, publicador);
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("segunda comprobación: si otra confirmación ya rechazó el intento, devuelve ese estado sin tocarlo")
    void otraConfirmacionLoRechazo() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        intentos.alBloquear = () -> intento.rechazar("Rechazado antes", AHORA);

        Confirmado confirmado = servicio.aplicar(intento.id(), COBRO, resultado(EstadoCobro.APROBADO, null), VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo("Rechazado antes");
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("segunda comprobación: un resultado de otro cobro no se aplica al intento")
    void otroCobro() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));

        Confirmado confirmado = servicio.aplicar(intento.id(), "otro-cobro", resultado(EstadoCobro.APROBADO, null),
                VIGENCIA);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(intento.estaPendiente()).isTrue();
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("cerrar la página sin cobro: bloquea la fila y deja el intento RECHAZADO con el motivo, sin aplicar pagos")
    void cierraLaPaginaSinCobro() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));

        PagoEnLinea pago = servicio.cerrarPaginaSinCobro(intento.id(), COBRO);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo("La página de pago se cerró porque eligió pagar con una tarjeta guardada.");
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(intentos.bloqueos).isEqualTo(1);
        assertThat(intentos.guardados).isEqualTo(1);
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("cerrar la página de un intento que otro camino ya resolvió: no se toca")
    void cierraLaPaginaYaResuelta() {
        IntentoPago intento = pendiente(Duration.ofMinutes(5));
        intento.aprobar(AHORA);

        PagoEnLinea pago = servicio.cerrarPaginaSinCobro(intento.id(), COBRO);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.motivo()).isNull();
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("un intento que ya no existe responde como no encontrado")
    void noExiste() {
        assertThatThrownBy(() -> servicio.aplicar(IntentoPagoId.nuevo(), COBRO, resultado(EstadoCobro.APROBADO, null),
                VIGENCIA))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);
    }
}
