package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase.Confirmado;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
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
import co.crediya.cartera.domain.MetodoPagoIntento;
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
 * Cómo se aplica el resultado de una consulta a un intento con {@code TARJETA_GUARDADA}: es la misma lógica que usan la
 * confirmación y el reconciliador. Un cobro con tarjeta no tiene página donde reintentar, así que un fallo informado cierra
 * el intento al instante, y un cobro que todavía no se ve se espera solo mientras dure la vigencia. Los intentos de la
 * {@code PAGINA} conservan su comportamiento de siempre.
 */
@ExtendWith(MockitoExtension.class)
class AplicarResultadoCobroTarjetaTest {

    private static final Instant AHORA = Instant.parse("2026-12-21T23:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);
    private static final String COBRO = "ch1";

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
        lenient().when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
    }

    private IntentoPago pendiente(MetodoPagoIntento metodo, Duration edad) {
        Instant creado = AHORA.minus(edad);
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                metodo, creado);
        if (metodo == MetodoPagoIntento.PAGINA) {
            intento.registrarCobro(COBRO, "https://pago/" + COBRO, creado);
        } else {
            intento.registrarCobroDeTarjeta(COBRO, null, creado);
        }
        intentos.guardar(intento);
        intentos.guardados = 0;
        return intento;
    }

    private Confirmado aplicar(IntentoPago intento, EstadoCobro estado, String motivo) {
        return servicio.aplicar(intento.id(), COBRO, new ResultadoCobro(estado, motivo), VIGENCIA);
    }

    @Test
    @DisplayName("tarjeta, cobro completado: aprueba y aplica el pago, igual que en la página")
    void aprobado() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.APROBADO, null);

        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(publicador).publicar(any());
    }

    @Test
    @DisplayName("tarjeta, cobro rechazado: RECHAZADO con el motivo de la pasarela")
    void rechazado() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.RECHAZADO, "revertido");

        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo("revertido");
    }

    @Test
    @DisplayName("tarjeta, cobro en proceso: igual que hoy, PENDIENTE en marcha sin URL y sin tocar la base de datos")
    void enProceso() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.EN_PROCESO, null);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO);
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("tarjeta, pendiente con motivo de fallo: RECHAZADO enseguida con ese motivo, aunque esté dentro de la vigencia")
    void pendienteConFalloSeRechazaAlInstante() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.PENDIENTE, "Fondos insuficientes");

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo("Fondos insuficientes");
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("tarjeta, pendiente sin motivo dentro de la vigencia: en marcha («Estamos confirmando...»), sin cambios")
    void pendienteSinMotivoDentroDeLaVigencia() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.PENDIENTE, null);

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isNull();
        assertThat(confirmado.pago().motivo())
                .isEqualTo("Estamos confirmando el pago con Openpay. Espere unos minutos y vuelva a consultar.");
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intentos.guardados).isZero();
    }

    @Test
    @DisplayName("tarjeta, pendiente sin motivo pasada la vigencia: RECHAZADO con el motivo de vencimiento")
    void pendienteSinMotivoVencido() {
        IntentoPago intento = pendiente(MetodoPagoIntento.TARJETA_GUARDADA, Duration.ofMinutes(61));

        Confirmado confirmado = aplicar(intento, EstadoCobro.PENDIENTE, null);

        assertThat(confirmado.cambio()).isTrue();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(confirmado.pago().motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
    }

    @Test
    @DisplayName("página, pendiente con motivo de fallo: sigue PENDIENTE con su URL y el motivo (sin cambios respecto a hoy)")
    void paginaConservaSuComportamiento() {
        IntentoPago intento = pendiente(MetodoPagoIntento.PAGINA, Duration.ofMinutes(5));

        Confirmado confirmado = aplicar(intento, EstadoCobro.PENDIENTE, "Fondos insuficientes");

        assertThat(confirmado.cambio()).isFalse();
        assertThat(confirmado.pago().estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(confirmado.pago().urlPago()).isEqualTo("https://pago/" + COBRO);
        assertThat(confirmado.pago().motivo()).isEqualTo("Fondos insuficientes");
    }

    @Test
    @DisplayName("la hora del plazo usa el formato de Bogotá, con espacios normales")
    void formatoDelPlazo() {
        // 23:00 UTC es 18:00 en Bogotá.
        assertThat(AplicarResultadoCobroService.formatearPlazo(AHORA)).isEqualTo("21 de diciembre a las 6:00 p. m.");
    }
}
