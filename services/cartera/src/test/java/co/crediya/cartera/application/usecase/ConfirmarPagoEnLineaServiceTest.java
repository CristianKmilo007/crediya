package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.Dinero;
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
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas del caso de uso «confirmar el pago en línea»: de quién es el intento, cuándo se consulta a la pasarela y qué
 * pasa cuando la pasarela no responde. La lógica de aplicar cada resultado se prueba en
 * {@link AplicarResultadoCobroServiceTest}.
 */
@ExtendWith(MockitoExtension.class)
class ConfirmarPagoEnLineaServiceTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final ClienteId OTRO = new ClienteId("CLI-002");
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    /** Lo máximo que se espera a que Openpay termine un pago que informa en marcha, desde que se creó el intento. */
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PublicadorEventosPort publicador;
    @Mock
    PasarelaPagosPort pasarela;

    private final RepositorioDeIntentosDePrueba intentos = new RepositorioDeIntentosDePrueba();
    private ConfirmarPagoEnLineaService servicio;
    private Credito credito;

    @BeforeEach
    void preparar() {
        AplicarResultadoCobroService aplicador = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        servicio = new ConfirmarPagoEnLineaService(intentos, new ConfirmadorDeCobros(pasarela, aplicador, VIGENCIA));
        credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
    }

    private IntentoPago intento(Duration edad, boolean conCobro) {
        Instant creado = AHORA.minus(edad);
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                creado);
        if (conCobro) {
            intento.registrarCobro("trx1", "https://pago/trx1", creado);
        }
        intentos.guardar(intento);
        intentos.guardados = 0;
        return intento;
    }

    @Test
    @DisplayName("cobro completado: aplica el pago, aprueba el intento y responde APROBADO sin URL de pago")
    void aprobado() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.intentoId()).isEqualTo(intento.id());
        assertThat(pago.creditoId()).isEqualTo(credito.id());
        assertThat(pago.numeroCuota()).isEqualTo(1);
        assertThat(pago.valor()).isEqualTo(CUOTA);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(publicador).publicar(any());
    }

    @Test
    @DisplayName("confirmar dos veces: la segunda devuelve el mismo estado sin llamar a la pasarela ni aplicar otro pago")
    void confirmarDosVeces() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));

        PagoEnLinea primera = servicio.confirmar(intento.id(), CLIENTE);
        PagoEnLinea segunda = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(segunda).isEqualTo(primera);
        verify(pasarela).consultarCobro(any()); // una sola vez en total
        verify(publicador).publicar(any()); // el pago se aplicó una sola vez
        assertThat(credito.cuotasPagadas()).isEqualTo(1);
    }

    @Test
    @DisplayName("cobro rechazado: responde RECHAZADO con el motivo y la cuota sigue sin pagar")
    void rechazado() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "Tarjeta rechazada"));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo("Tarjeta rechazada");
        assertThat(pago.urlPago()).isNull();
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("cobro pendiente: el intento sigue PENDIENTE y conserva su URL de pago")
    void pendiente() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        assertThat(pago.motivo()).isNull();
    }

    @Test
    @DisplayName("cobro pendiente pasada la vigencia: el intento vence y responde RECHAZADO con el motivo de vencimiento")
    void pendienteVencido() {
        IntentoPago intento = intento(VIGENCIA.plusMinutes(1), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
    }

    @Test
    @DisplayName("pago en marcha: responde PENDIENTE sin URL y con el motivo, aunque el intento sea más viejo que la vigencia del intento")
    void enProcesoNoVence() {
        IntentoPago intento = intento(VIGENCIA.plusMinutes(30), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO);
        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intentos.guardados).isZero();
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("pago en marcha más viejo que la vigencia del pago en curso: RECHAZADO con su motivo, sin URL")
    void enProcesoVencido() {
        IntentoPago intento = intento(VIGENCIA_EN_CURSO.plusMinutes(1), true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO_VENCIDO);
    }

    @Test
    @DisplayName("sin pago pero con un intento fallido: PENDIENTE con la URL y el motivo del último fallo")
    void pendienteConFallo() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id()))
                .thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, "Tarjeta rechazada"));

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        assertThat(pago.motivo()).isEqualTo("Tarjeta rechazada");
    }

    @Test
    @DisplayName("un intento terminado se devuelve tal cual y la pasarela no se consulta")
    void intentosTerminadosNoConsultanLaPasarela() {
        IntentoPago aprobado = intento(Duration.ofMinutes(5), true);
        aprobado.aprobar(AHORA);
        IntentoPago rechazado = intento(Duration.ofMinutes(5), true);
        rechazado.rechazar("Rechazado", AHORA);
        IntentoPago fallido = intento(Duration.ofMinutes(5), false);
        fallido.marcarFallido("La pasarela no pudo crear el cobro", AHORA);

        assertThat(servicio.confirmar(aprobado.id(), CLIENTE).estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        PagoEnLinea r = servicio.confirmar(rechazado.id(), CLIENTE);
        assertThat(r.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(r.motivo()).isEqualTo("Rechazado");
        PagoEnLinea f = servicio.confirmar(fallido.id(), CLIENTE);
        assertThat(f.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(f.motivo()).isEqualTo("La pasarela no pudo crear el cobro");

        verifyNoInteractions(pasarela, creditos, publicador);
        assertThat(intentos.bloqueos).isZero();
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("un pendiente sin cobro se devuelve tal cual: no hay nada que consultar en la pasarela")
    void pendienteSinCobro() {
        IntentoPago intento = intento(Duration.ofSeconds(5), false);

        PagoEnLinea pago = servicio.confirmar(intento.id(), CLIENTE);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        verifyNoInteractions(pasarela, creditos, publicador);
        assertThat(intentos.bloqueos).isZero();
    }

    @Test
    @DisplayName("pasarela caída: se lanza PasarelaNoDisponibleException y el intento queda sin cambios")
    void pasarelaCaida() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.consultarCobro(intento.id())).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(() -> servicio.confirmar(intento.id(), CLIENTE))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intento.motivo()).isNull();
        assertThat(intentos.bloqueos).isZero();
        assertThat(intentos.guardados).isZero();
        verifyNoInteractions(creditos, publicador);
    }

    @Test
    @DisplayName("el intento de otro cliente y uno inexistente responden igual: CREDITO_NO_ENCONTRADO, sin llamar a la pasarela")
    void ajenoOInexistente() {
        IntentoPago ajeno = intento(Duration.ofMinutes(5), true);
        IntentoPagoId inexistente = IntentoPagoId.nuevo();

        assertThatThrownBy(() -> servicio.confirmar(ajeno.id(), OTRO))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);
        assertThatThrownBy(() -> servicio.confirmar(inexistente, CLIENTE))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);

        // El mensaje solo repite el identificador que pidió el cliente: no delata si el intento existe.
        assertThat(mensajeDeNoEncontrado(ajeno.id(), OTRO)).isEqualTo("No existe el intento de pago " + ajeno.id());
        assertThat(mensajeDeNoEncontrado(inexistente, CLIENTE)).isEqualTo("No existe el intento de pago " + inexistente);
        verify(pasarela, never()).consultarCobro(any());
        assertThat(ajeno.estaPendiente()).isTrue();
    }

    // ---- Cerrar la página de pago (ConfirmadorDeCobros.cerrarPagina) ----

    /** El confirmador real, con el repositorio en memoria, para probar el cierre de la página. */
    private ConfirmadorDeCobros confirmador() {
        AplicarResultadoCobroService aplicador = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        return new ConfirmadorDeCobros(pasarela, aplicador, VIGENCIA);
    }

    @Test
    @DisplayName("cerrar la página sin pago: cierra, vuelve a consultar y deja el intento RECHAZADO con el motivo")
    void cierraLaPaginaSinPago() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.cerrarPagina("trx1")).thenReturn(true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = confirmador().cerrarPagina(intento);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_PAGINA_CERRADA);
        InOrder orden = inOrder(pasarela);
        orden.verify(pasarela).cerrarPagina("trx1");
        orden.verify(pasarela).consultarCobro(intento.id());
    }

    @Test
    @DisplayName("cerrar la página y encontrar un pago: aplica el pago y no rechaza el intento")
    void cierraLaPaginaYEncuentraElPago() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.cerrarPagina("trx1")).thenReturn(true);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));

        PagoEnLinea pago = confirmador().cerrarPagina(intento);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(publicador).publicar(any());
    }

    @Test
    @DisplayName("la pasarela no cierra la página: el intento sigue PENDIENTE con su URL")
    void noPuedeCerrarLaPagina() {
        IntentoPago intento = intento(Duration.ofMinutes(5), true);
        when(pasarela.cerrarPagina("trx1")).thenReturn(false);
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = confirmador().cerrarPagina(intento);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        assertThat(intentos.guardados).isZero();
    }

    private String mensajeDeNoEncontrado(IntentoPagoId id, ClienteId cliente) {
        try {
            servicio.confirmar(id, cliente);
        } catch (RecursoNoEncontradoException e) {
            return e.getMessage();
        }
        throw new AssertionError("Se esperaba RecursoNoEncontradoException");
    }
}
