package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.Resultado;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.MetodoPagoIntento;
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
 * Pruebas de {@link AplicarResultadoCobroService#aplicarCobroDeTarjeta} y de
 * {@link AplicarResultadoCobroService#marcarFallidoElCobroDeTarjeta}: cómo se aplica, bajo el bloqueo de la fila, lo que la
 * pasarela respondió al cobro con tarjeta guardada sobre un intento que se registró con un cobro provisional. Cada
 * respuesta posible, y que NO se cambie nada si el intento ya no está PENDIENTE o su cobro ya no es el provisional.
 */
@ExtendWith(MockitoExtension.class)
class AplicarCobroDeTarjetaTest {

    private static final Instant AHORA = Instant.parse("2026-12-21T23:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PublicadorEventosPort publicador;

    private final RepositorioDeIntentosDePrueba intentos = new RepositorioDeIntentosDePrueba();
    private AplicarResultadoCobroService servicio;
    private Credito credito;
    private IntentoPago intento;
    private String provisional;

    @BeforeEach
    void preparar() {
        servicio = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        lenient().when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
        intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                MetodoPagoIntento.TARJETA_GUARDADA, AHORA.minusSeconds(3));
        provisional = PagarConTarjetaService.PREFIJO_COBRO + intento.id();
        intento.registrarCobroDeTarjeta(provisional, null, AHORA.minusSeconds(3));
        intentos.guardar(intento);
        intentos.guardados = 0;
    }

    private PagoEnLinea aplicar(Resultado resultado, String id, String url, String motivo) {
        return servicio.aplicarCobroDeTarjeta(intento.id(), provisional,
                new ResultadoCobroConTarjeta(resultado, id, url, motivo));
    }

    @Test
    @DisplayName("COMPLETADO: pone el cobro real, aprueba, paga la cuota una vez y publica pago.aplicado una vez")
    void completado() {
        PagoEnLinea pago = aplicar(Resultado.COMPLETADO, "ch1", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.transaccionId()).isEqualTo("ch1");
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(creditos, times(1)).guardar(credito);
        verify(publicador, times(1)).publicar(any());
        assertThat(intentos.bloqueos).isEqualTo(1);
    }

    @Test
    @DisplayName("COMPLETADO sin identificador: conserva el cobro provisional")
    void completadoSinId() {
        aplicar(Resultado.COMPLETADO, null, null, null);

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.transaccionId()).isEqualTo(provisional);
    }

    @Test
    @DisplayName("COMPLETADO sobre una cuota que ya estaba pagada: aprueba con la nota de reembolso y no la paga otra vez")
    void completadoConLaCuotaYaPagada() {
        credito.aplicarPago(1, AHORA);
        credito.extraerEventos();

        PagoEnLinea pago = aplicar(Resultado.COMPLETADO, "ch1", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_CUOTA_YA_PAGADA);
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("EN_CURSO con URL: pone el cobro real y la URL del 3D Secure y responde PENDIENTE con la URL")
    void enCursoConUrl() {
        PagoEnLinea pago = aplicar(Resultado.EN_CURSO, "ch1", "https://banco.prueba/3ds", null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://banco.prueba/3ds");
        assertThat(intento.transaccionId()).isEqualTo("ch1");
        assertThat(intento.urlPago()).isEqualTo("https://banco.prueba/3ds");
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("EN_CURSO sin URL: pone el cobro real y responde en marcha, sin URL")
    void enCursoSinUrl() {
        PagoEnLinea pago = aplicar(Resultado.EN_CURSO, "ch1", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(PagarConTarjetaService.MOTIVO_EN_MARCHA);
        assertThat(intento.transaccionId()).isEqualTo("ch1");
    }

    @Test
    @DisplayName("RECHAZADO: rechaza el intento con el motivo y no paga nada")
    void rechazado() {
        PagoEnLinea pago = aplicar(Resultado.RECHAZADO, null, null, "La tarjeta no tiene fondos suficientes.");

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo("La tarjeta no tiene fondos suficientes.");
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isFalse();
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("INCIERTO sin identificador: no cambia el intento (queda con el cobro provisional) y responde en marcha")
    void inciertoSinId() {
        PagoEnLinea pago = aplicar(Resultado.INCIERTO, null, null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.motivo()).isEqualTo(PagarConTarjetaService.MOTIVO_INCIERTO);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.transaccionId()).isEqualTo(provisional);
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("INCIERTO con un identificador real: reemplaza el provisional y responde en marcha")
    void inciertoConId() {
        PagoEnLinea pago = aplicar(Resultado.INCIERTO, "ch9", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.motivo()).isEqualTo(PagarConTarjetaService.MOTIVO_INCIERTO);
        assertThat(intento.transaccionId()).isEqualTo("ch9");
    }

    @Test
    @DisplayName("si el intento ya está APROBADO no cambia nada y responde su estado actual")
    void yaAprobado() {
        intento.aprobar(AHORA);

        PagoEnLinea pago = aplicar(Resultado.COMPLETADO, "ch1", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.transaccionId()).isEqualTo(provisional);
        assertThat(intentos.guardados).isZero();
        verify(creditos, never()).guardar(any());
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("si el intento ya está RECHAZADO no cambia nada, aunque la pasarela diga COMPLETADO")
    void yaRechazado() {
        intento.rechazar("vencido", AHORA);

        PagoEnLinea pago = aplicar(Resultado.COMPLETADO, "ch1", null, null);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo("vencido");
        assertThat(intento.transaccionId()).isEqualTo(provisional);
        assertThat(intentos.guardados).isZero();
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("si el cobro ya no es el provisional no cambia nada")
    void otroCobro() {
        PagoEnLinea pago = servicio.aplicarCobroDeTarjeta(intento.id(), "por-confirmar-otro",
                new ResultadoCobroConTarjeta(Resultado.COMPLETADO, "ch1", null, null));

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.transaccionId()).isEqualTo(provisional);
        assertThat(intentos.guardados).isZero();
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("un intento que no existe responde 404 intento de pago")
    void noExiste() {
        assertThatThrownBy(() -> servicio.aplicarCobroDeTarjeta(IntentoPagoId.nuevo(), provisional,
                new ResultadoCobroConTarjeta(Resultado.COMPLETADO, "ch1", null, null)))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    // ---- La pasarela rechazó la solicitud ----

    @Test
    @DisplayName("solicitud rechazada: marca FALLIDO con el motivo bajo el bloqueo, si sigue PENDIENTE con el cobro provisional")
    void fallido() {
        PagoEnLinea pago = servicio.marcarFallidoElCobroDeTarjeta(intento.id(), provisional,
                PagarConTarjetaService.MOTIVO_PASARELA);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intento.motivo()).isEqualTo(PagarConTarjetaService.MOTIVO_PASARELA);
        assertThat(intentos.bloqueos).isEqualTo(1);
    }

    @Test
    @DisplayName("solicitud rechazada: si la confirmación ya resolvió el intento, no lo toca")
    void fallidoYaResuelto() {
        intento.aprobar(AHORA);

        PagoEnLinea pago = servicio.marcarFallidoElCobroDeTarjeta(intento.id(), provisional,
                PagarConTarjetaService.MOTIVO_PASARELA);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intentos.guardados).isZero();
    }
}
