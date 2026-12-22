package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.CobroCreado;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.SolicitudCobro;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas del caso de uso «iniciar un pago en línea». El crédito y la pasarela son dobles de Mockito; el repositorio
 * de intentos es un doble en memoria que guarda una foto de cada {@code guardar}, para comprobar el orden de los
 * estados (primero PENDIENTE sin cobro, luego con cobro).
 */
@ExtendWith(MockitoExtension.class)
class IniciarPagoEnLineaServiceTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    /** Espera tras la cual un intento pendiente sin cobro se considera abandonado. */
    private static final Duration ESPERA = Duration.ofSeconds(60);
    /** Vigencia de un intento pendiente con cobro: pasada, se da por vencido. */
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    /** Lo máximo que se espera a que Openpay termine un pago que informa en marcha, desde que se creó el intento. */
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PasarelaPagosPort pasarela;
    @Mock
    PublicadorEventosPort publicador;

    private final IntentosEnMemoria intentos = new IntentosEnMemoria();
    private IniciarPagoEnLineaService servicio;

    /** Foto de un intento en el momento de guardarlo. */
    private record Foto(IntentoPagoId id, EstadoIntentoPago estado, String transaccionId, String motivo) {
    }

    /** Repositorio en memoria: un intento por identificador y el historial de fotos de cada guardado. */
    private static final class IntentosEnMemoria implements IntentoPagoRepositoryPort {
        final List<IntentoPago> guardados = new ArrayList<>();
        final List<Foto> fotos = new ArrayList<>();
        boolean fallaPorPagoEnCurso;
        /** Si es verdadero, guardar un intento FALLIDO lanza un error (la base de datos se cae al registrar el fallo). */
        boolean fallaAlGuardarFallido;

        @Override
        public void guardar(IntentoPago intento) {
            if (fallaAlGuardarFallido && intento.estado() == EstadoIntentoPago.FALLIDO) {
                throw new IllegalStateException("base de datos caída");
            }
            if (fallaPorPagoEnCurso && guardados.stream().noneMatch(i -> i.id().equals(intento.id()))) {
                throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_CURSO, "Ya hay un pago en curso");
            }
            if (guardados.stream().noneMatch(i -> i.id().equals(intento.id()))) {
                guardados.add(intento);
            }
            fotos.add(new Foto(intento.id(), intento.estado(), intento.transaccionId(), intento.motivo()));
        }

        @Override
        public Optional<IntentoPago> buscarPorId(IntentoPagoId id) {
            return guardados.stream().filter(i -> i.id().equals(id)).findFirst();
        }

        @Override
        public Optional<IntentoPago> buscarPorIdParaActualizar(IntentoPagoId id) {
            return buscarPorId(id);
        }

        @Override
        public Optional<IntentoPago> buscarPendiente(CreditoId creditoId, int numeroCuota) {
            return guardados.stream().filter(i -> i.creditoId().equals(creditoId)
                    && i.numeroCuota() == numeroCuota && i.estaPendiente()).findFirst();
        }

        @Override
        public List<IntentoPago> buscarPendientesConCobro(Instant desde, Instant hasta, int limite) {
            return List.of();
        }
    }

    @BeforeEach
    void preparar() {
        // El confirmador es real (con el repositorio en memoria y el pago aplicado de verdad): solo la pasarela y el
        // crédito son dobles. Así se prueba el camino completo de «reconciliar antes de reutilizar».
        AplicarResultadoCobroService aplicarResultado = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        ConfirmadorDeCobros confirmador = new ConfirmadorDeCobros(pasarela, aplicarResultado, VIGENCIA);
        servicio = new IniciarPagoEnLineaService(creditos, intentos, pasarela, RELOJ, confirmador,
                "http://localhost:8080/", ESPERA, VIGENCIA);
    }

    private static Credito credito(ClienteId cliente) {
        Credito credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), cliente,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA, Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        return credito;
    }

    private Credito creditoPropio() {
        Credito credito = credito(CLIENTE);
        when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
        return credito;
    }

    @Test
    @DisplayName("camino feliz: guarda el intento PENDIENTE, crea el cobro y lo guarda con el cobro registrado")
    void caminoFeliz() {
        Credito credito = creditoPropio();
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx1", "https://pago/trx1"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana Pérez", 1);

        // Dos guardados del mismo intento: primero sin cobro, luego con él.
        assertThat(intentos.fotos).hasSize(2);
        assertThat(intentos.fotos.get(0).estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intentos.fotos.get(0).transaccionId()).isNull();
        assertThat(intentos.fotos.get(1).estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intentos.fotos.get(1).transaccionId()).isEqualTo("trx1");
        IntentoPago guardado = intentos.guardados.get(0);
        assertThat(guardado.pasarela()).isEqualTo("openpay");
        assertThat(guardado.valor()).isEqualTo(CUOTA);
        assertThat(guardado.numeroCuota()).isEqualTo(1);
        assertThat(guardado.clienteId()).isEqualTo(CLIENTE);
        assertThat(guardado.creadoEn()).isEqualTo(AHORA);

        // La pasarela recibe el valor completo, la referencia, la URL de retorno (sin barra doble) y el pagador.
        ArgumentCaptor<SolicitudCobro> solicitud = ArgumentCaptor.forClass(SolicitudCobro.class);
        verify(pasarela).crearCobro(solicitud.capture());
        assertThat(solicitud.getValue().valor()).isEqualTo(CUOTA);
        assertThat(solicitud.getValue().referencia()).isEqualTo(guardado.id());
        assertThat(solicitud.getValue().urlRetorno()).isEqualTo("http://localhost:8080/creditos/pagos/" + guardado.id());
        assertThat(solicitud.getValue().pagador().clienteId()).isEqualTo(CLIENTE);
        assertThat(solicitud.getValue().pagador().nombre()).isEqualTo("Ana Pérez");
        // La aplicación calcula el plazo a partir de la creación del intento; el adaptador solo lo formatea.
        assertThat(solicitud.getValue().cierraPagina()).isEqualTo(AHORA.plus(VIGENCIA));
        assertThat(solicitud.getValue().descripcion())
                .isEqualTo("CrediYa - cuota 1 del crédito " + credito.id().valor().toString().substring(0, 8));

        assertThat(pago.intentoId()).isEqualTo(guardado.id());
        assertThat(pago.creditoId()).isEqualTo(credito.id());
        assertThat(pago.numeroCuota()).isEqualTo(1);
        assertThat(pago.valor()).isEqualTo(CUOTA);
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
    }

    @Test
    @DisplayName("repetir: un intento pendiente con cobro, aún pendiente y vigente, se reutiliza sin crear otro cobro")
    void reutilizaElPendienteConCobro() {
        Credito credito = creditoPropio();
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx1", "https://pago/trx1"));
        PagoEnLinea primero = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);
        when(pasarela.consultarCobro(primero.intentoId())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea segundo = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(segundo).isEqualTo(primero);
        verify(pasarela).crearCobro(any()); // una sola vez en total
        assertThat(intentos.guardados).hasSize(1);
    }

    @Test
    @DisplayName("una página de pago abierta se reutiliza y nunca se cierra")
    void noCierraLaPaginaAbierta() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(5));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.intentoId()).isEqualTo(existente.id());
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        verify(pasarela, never()).cerrarPagina(any());
        verify(pasarela, never()).crearCobro(any());
    }

    @Test
    @DisplayName("un pendiente sin cobro y reciente (otra petición espera a la pasarela) responde 409 PAGO_EN_CURSO sin tocarlo")
    void noReclamaUnPendienteReciente() {
        Credito credito = creditoPropio();
        // Creado hace 10 s con el reloj fijo: aún dentro de la espera de 60 s.
        IntentoPago enVuelo = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                AHORA.minusSeconds(10));
        intentos.guardar(enVuelo);
        intentos.fotos.clear();

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .hasMessage(IniciarPagoEnLineaService.MENSAJE_PAGO_EN_CURSO)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGO_EN_CURSO);

        verify(pasarela, never()).crearCobro(any());
        assertThat(enVuelo.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(enVuelo.motivo()).isNull();
        assertThat(intentos.fotos).isEmpty();
        assertThat(intentos.guardados).containsExactly(enVuelo);
    }

    @Test
    @DisplayName("un pendiente sin cobro que ya superó la espera (interrumpido) se marca FALLIDO y se crea un intento nuevo")
    void reemplazaElPendienteSinCobro() {
        Credito credito = creditoPropio();
        // Creado hace 10 minutos con el reloj fijo: ya pasó la espera de 60 s.
        IntentoPago huerfano = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                AHORA.minusSeconds(600));
        intentos.guardar(huerfano);
        intentos.fotos.clear();
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx2", "https://pago/trx2"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(huerfano.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(huerfano.motivo()).isNotBlank();
        assertThat(pago.intentoId()).isNotEqualTo(huerfano.id());
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx2");
        // Orden: primero se cierra el huérfano, luego nace el nuevo.
        assertThat(intentos.fotos.get(0).id()).isEqualTo(huerfano.id());
        assertThat(intentos.fotos.get(0).estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intentos.fotos.get(1).id()).isEqualTo(pago.intentoId());
    }

    @Test
    @DisplayName("si la pasarela falla, el intento queda FALLIDO y el error se relanza; el cliente puede reintentar")
    void pasarelaFalla() {
        Credito credito = creditoPropio();
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        IntentoPago intento = intentos.guardados.get(0);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intento.motivo()).isNotBlank();
        assertThat(intento.tieneCobro()).isFalse();
        // Ya no hay pendiente: el siguiente intento del cliente crea otro cobro.
        assertThat(intentos.buscarPendiente(credito.id(), 1)).isEmpty();
    }

    @Test
    @DisplayName("si además falla registrar el FALLIDO, se lanza el error de la pasarela con el otro como suprimido")
    void conservaElErrorDeLaPasarela() {
        Credito credito = creditoPropio();
        when(pasarela.nombre()).thenReturn("openpay");
        PasarelaNoDisponibleException original = new PasarelaNoDisponibleException();
        when(pasarela.crearCobro(any())).thenThrow(original);
        intentos.fallaAlGuardarFallido = true;

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isSameAs(original)
                .hasSuppressedException(new IllegalStateException("base de datos caída"));
    }

    @Test
    @DisplayName("el crédito de otro cliente o inexistente responde 404 y no toca la pasarela ni los intentos")
    void creditoAjeno() {
        Credito ajeno = credito(new ClienteId("CLI-002"));
        when(creditos.buscarPorId(ajeno.id())).thenReturn(Optional.of(ajeno));
        CreditoId inexistente = CreditoId.nuevo();
        when(creditos.buscarPorId(inexistente)).thenReturn(Optional.empty());

        for (CreditoId id : List.of(ajeno.id(), inexistente)) {
            assertThatThrownBy(() -> servicio.iniciar(id, CLIENTE, "Ana", 1))
                    .isInstanceOf(RecursoNoEncontradoException.class)
                    .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);
        }
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.fotos).isEmpty();
    }

    @Test
    @DisplayName("una cuota que no se puede pagar propaga la excepción del dominio sin crear intento ni cobro")
    void cuotaNoPagable() {
        Credito credito = creditoPropio();
        credito.aplicarPago(1, AHORA);

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_YA_PAGADA);
        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 5))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_FUERA_DE_ORDEN);
        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 99))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_NO_ENCONTRADA);
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.fotos).isEmpty();
    }

    @Test
    @DisplayName("PAGO_EN_CURSO (otra petición ganó la carrera) se propaga sin llamar a la pasarela")
    void pagoEnCursoSePropaga() {
        Credito credito = creditoPropio();
        when(pasarela.nombre()).thenReturn("openpay");
        intentos.fallaPorPagoEnCurso = true;

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGO_EN_CURSO);
        verify(pasarela, never()).crearCobro(any());
    }

    // ---- Reconciliar antes de reutilizar ----

    /** Un intento pendiente de la cuota 1 que ya tiene el cobro {@code trx1}, creado hace {@code edad}. */
    private IntentoPago pendienteConCobro(Credito credito, Duration edad) {
        Instant creado = AHORA.minus(edad);
        IntentoPago existente = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                creado);
        existente.registrarCobro("trx1", "https://pago/trx1", creado);
        intentos.guardar(existente);
        intentos.fotos.clear();
        return existente;
    }

    @Test
    @DisplayName("reutilizar, cobro completado: aplica el pago, responde APROBADO sin URL y no crea otro cobro")
    void reutilizarConCobroCompletado() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(5));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.intentoId()).isEqualTo(existente.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(existente.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(publicador).publicar(any());
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.guardados).containsExactly(existente);
    }

    @Test
    @DisplayName("reutilizar, cobro rechazado: el intento queda RECHAZADO y se crea un intento y un cobro nuevos")
    void reutilizarConCobroRechazado() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(5));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "Fondos insuficientes"));
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx2", "https://pago/trx2"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(existente.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(existente.motivo()).isEqualTo("Fondos insuficientes");
        assertThat(pago.intentoId()).isNotEqualTo(existente.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx2");
        assertThat(credito.cuotasPagadas()).isZero();
        assertThat(intentos.guardados).hasSize(2);
    }

    @Test
    @DisplayName("reutilizar, cobro pendiente y más joven que la vigencia: se reutiliza el intento y su URL")
    void reutilizarPendienteVigente() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, VIGENCIA.minusMinutes(1));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.intentoId()).isEqualTo(existente.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        assertThat(pago.motivo()).isNull();
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.fotos).isEmpty();
    }

    @Test
    @DisplayName("reutilizar, cobro pendiente y más viejo que la vigencia: el intento vence y se crea uno nuevo")
    void reutilizarPendienteVencido() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, VIGENCIA.plusMinutes(1));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx2", "https://pago/trx2"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(existente.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(existente.motivo()).isEqualTo("El intento de pago venció sin completarse. Inicie un nuevo pago.");
        assertThat(pago.intentoId()).isNotEqualTo(existente.id());
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx2");
    }

    @Test
    @DisplayName("reutilizar, pago en marcha (PSE o tarjeta): PENDIENTE sin URL y con el motivo, sin crear otra página ni vencer el intento")
    void reutilizarConPagoEnMarcha() {
        Credito credito = creditoPropio();
        // Más viejo que la vigencia del intento, pero dentro de la del pago en curso: sigue en marcha.
        IntentoPago existente = pendienteConCobro(credito, VIGENCIA.plusMinutes(30));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.intentoId()).isEqualTo(existente.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo())
                .isEqualTo("Tiene un pago en curso. Espere unos minutos a que se confirme y vuelva a consultar.");
        assertThat(existente.estaPendiente()).isTrue();
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.fotos).isEmpty();
        assertThat(intentos.guardados).containsExactly(existente);
    }

    @Test
    @DisplayName("reutilizar, pago en marcha más viejo que la vigencia del pago en curso: el intento se cierra y se crea uno nuevo en la misma petición")
    void reutilizarConPagoEnMarchaVencido() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, VIGENCIA_EN_CURSO.plusMinutes(1));
        when(pasarela.consultarCobro(existente.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx2", "https://pago/trx2"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(existente.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(existente.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_EN_PROCESO_VENCIDO);
        assertThat(pago.intentoId()).isNotEqualTo(existente.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx2");
        verify(pasarela).crearCobro(any());
    }

    @Test
    @DisplayName("reutilizar, pago en efectivo en marcha: PENDIENTE sin URL y con el motivo que dice hasta cuándo pagar en una tienda")
    void reutilizarConEfectivoEnMarcha() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(5));
        // AHORA es 2026-12-17T10:00Z: 5 h después son las 15:00Z, es decir 10:00 a. m. en Bogotá.
        when(pasarela.consultarCobro(existente.id())).thenReturn(
                new ResultadoCobro(EstadoCobro.EN_PROCESO, null, AHORA.plus(Duration.ofHours(30))));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        // 10:00Z + 30 h = 2026-12-18T16:00Z, que son las 11:00 a. m. en Bogotá.
        assertThat(pago.motivo()).isEqualTo("Tiene un pago en efectivo en curso. "
                + "Puede pagarlo en una tienda hasta el 18 de diciembre a las 11:00 a. m.");
        verify(pasarela, never()).crearCobro(any());
    }

    @Test
    @DisplayName("reutilizar, sin pago pero con un intento fallido: se reutiliza la página y la respuesta lleva el motivo del fallo")
    void reutilizarConUnFallo() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(10));
        when(pasarela.consultarCobro(existente.id()))
                .thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, "Fondos insuficientes"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(pago.intentoId()).isEqualTo(existente.id());
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx1");
        assertThat(pago.motivo()).isEqualTo("Fondos insuficientes");
        verify(pasarela, never()).crearCobro(any());
    }

    @Test
    @DisplayName("reutilizar, con un intento fallido y pasada la vigencia: vence y se crea un intento nuevo")
    void reutilizarConUnFalloVencido() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, VIGENCIA.plusMinutes(1));
        when(pasarela.consultarCobro(existente.id()))
                .thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, "Fondos insuficientes"));
        when(pasarela.nombre()).thenReturn("openpay");
        when(pasarela.crearCobro(any())).thenReturn(new CobroCreado("trx2", "https://pago/trx2"));

        PagoEnLinea pago = servicio.iniciar(credito.id(), CLIENTE, "Ana", 1);

        assertThat(existente.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(existente.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_VENCIDO);
        assertThat(pago.urlPago()).isEqualTo("https://pago/trx2");
    }

    @Test
    @DisplayName("reutilizar con la pasarela caída: se lanza PasarelaNoDisponibleException y no se cambia nada")
    void reutilizarConPasarelaCaida() {
        Credito credito = creditoPropio();
        IntentoPago existente = pendienteConCobro(credito, Duration.ofMinutes(5));
        when(pasarela.consultarCobro(existente.id())).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(() -> servicio.iniciar(credito.id(), CLIENTE, "Ana", 1))
                .isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(existente.estaPendiente()).isTrue();
        assertThat(existente.motivo()).isNull();
        verify(pasarela, never()).crearCobro(any());
        assertThat(intentos.fotos).isEmpty();
        assertThat(intentos.guardados).containsExactly(existente);
    }
}
