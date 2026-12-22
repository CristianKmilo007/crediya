package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.PasarelaPagosPort;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.EstadoCobro;
import co.crediya.cartera.application.port.out.PasarelaPagosPort.ResultadoCobro;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.Resultado;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.ResultadoCobroConTarjeta;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort.SolicitudCobroConTarjeta;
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
import co.crediya.cartera.domain.MetodoPagoIntento;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.Tarjeta;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas del caso de uso «pagar con una tarjeta guardada». El crédito, las pasarelas y el cliente de la pasarela son
 * dobles de Mockito; el repositorio de intentos es en memoria y la confirmación y la aplicación del pago son reales, para
 * probar el camino completo (incluido que el pago se aplique una sola vez y que un cobro incierto quede en manos del
 * reconciliador).
 */
@ExtendWith(MockitoExtension.class)
class PagarConTarjetaServiceTest {

    /** 18:00 en Bogotá. */
    private static final Instant AHORA = Instant.parse("2026-12-21T23:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Duration ESPERA = Duration.ofSeconds(60);
    private static final Duration VIGENCIA = Duration.ofMinutes(60);
    private static final Duration VIGENCIA_EN_CURSO = Duration.ofHours(2);
    private static final String CLIENTE_PASARELA = "cust1";
    private static final String TARJETA = "k9x2abc";
    private static final String SESION = "sesion_ABC-123";

    @Mock
    CreditoRepositoryPort creditos;
    @Mock
    PublicadorEventosPort publicador;
    @Mock
    ClientePasarelaRepositoryPort clientes;
    @Mock
    TarjetasPasarelaPort tarjetas;
    @Mock
    PasarelaPagosPort pasarela;

    private final RepositorioDeIntentosDePrueba intentos = new RepositorioDeIntentosDePrueba();
    private ConfirmadorDeCobros confirmador;
    private PagarConTarjetaService servicio;
    private Credito credito;

    @BeforeEach
    void preparar() {
        AplicarResultadoCobroService aplicar = new AplicarResultadoCobroService(intentos, creditos,
                new AplicarPagoService(creditos, publicador, RELOJ), RELOJ, VIGENCIA_EN_CURSO);
        confirmador = new ConfirmadorDeCobros(pasarela, aplicar, VIGENCIA);
        servicio = new PagarConTarjetaService(creditos, intentos, clientes, tarjetas, confirmador, aplicar, RELOJ,
                "http://sitio.prueba/", ESPERA, VIGENCIA);
        credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        lenient().when(tarjetas.nombre()).thenReturn("openpay");
        lenient().when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
        lenient().when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of(CLIENTE_PASARELA));
    }

    private void tarjetaExiste() {
        when(tarjetas.buscarTarjeta(CLIENTE_PASARELA, TARJETA))
                .thenReturn(Optional.of(new Tarjeta(TARJETA, "visa", "1111", null, null, null, null, null)));
    }

    private void cobroResponde(Resultado resultado, String id, String url, String motivo) {
        when(tarjetas.cobrarConTarjeta(any(), any()))
                .thenReturn(new ResultadoCobroConTarjeta(resultado, id, url, motivo));
    }

    private PagoEnLinea pagar() {
        return servicio.pagar(credito.id(), CLIENTE, 1, TARJETA, SESION);
    }

    private IntentoPago unicoIntento() {
        assertThat(intentos.intentos).hasSize(1);
        return intentos.intentos.get(0);
    }

    /** Un intento de la página de pago de esta cuota, con cobro y URL, creado hace {@code edad}. */
    private IntentoPago intentoDePagina(Duration edad) {
        Instant creado = AHORA.minus(edad);
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                creado);
        intento.registrarCobro("chk1", "https://pago/chk1", creado);
        intentos.guardar(intento);
        return intento;
    }

    // ---- Cobro ----

    @Test
    @DisplayName("cobro completado: registra el cobro, aplica el pago una sola vez y responde APROBADO sin URL")
    void aprobado() {
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isNull();
        IntentoPago intento = unicoIntento();
        assertThat(intento.metodoPago()).isEqualTo(MetodoPagoIntento.TARJETA_GUARDADA);
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.transaccionId()).isEqualTo("ch1");
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(creditos).guardar(credito);
        verify(publicador, times(1)).publicar(any());
        // El pago pasó por el camino con bloqueo de la fila.
        assertThat(intentos.bloqueos).isEqualTo(1);
    }

    @Test
    @DisplayName("el cobro lleva el intento como referencia, la tarjeta, la sesión, la descripción y la URL de retorno")
    void solicitudDelCobro() {
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        pagar();

        ArgumentCaptor<SolicitudCobroConTarjeta> captor = ArgumentCaptor.forClass(SolicitudCobroConTarjeta.class);
        verify(tarjetas).cobrarConTarjeta(org.mockito.ArgumentMatchers.eq(CLIENTE_PASARELA), captor.capture());
        SolicitudCobroConTarjeta solicitud = captor.getValue();
        IntentoPago intento = unicoIntento();
        assertThat(solicitud.referencia()).isEqualTo(intento.id());
        assertThat(solicitud.valor()).isEqualTo(CUOTA);
        assertThat(solicitud.tarjetaId()).isEqualTo(TARJETA);
        assertThat(solicitud.deviceSessionId()).isEqualTo(SESION);
        assertThat(solicitud.descripcion())
                .isEqualTo("CrediYa - cuota 1 del crédito " + credito.id().valor().toString().substring(0, 8));
        assertThat(solicitud.urlRetorno()).isEqualTo("http://sitio.prueba/creditos/pagos/" + intento.id());
        // La sesión del dispositivo no se imprime.
        assertThat(solicitud.toString()).doesNotContain(SESION).doesNotContain(TARJETA);
    }

    @Test
    @DisplayName("rechazo: el intento queda RECHAZADO con el motivo, la respuesta es RECHAZADO y no se aplica ningún pago")
    void rechazado() {
        tarjetaExiste();
        cobroResponde(Resultado.RECHAZADO, null, null, "La tarjeta no tiene fondos suficientes.");

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.motivo()).isEqualTo("La tarjeta no tiene fondos suficientes.");
        assertThat(pago.urlPago()).isNull();
        assertThat(unicoIntento().estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isFalse();
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("3D Secure: el intento queda PENDIENTE con el cobro y la URL, y la respuesta la entrega")
    void tresDSecure() {
        tarjetaExiste();
        cobroResponde(Resultado.EN_CURSO, "ch1", "https://banco.prueba/3ds", null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isEqualTo("https://banco.prueba/3ds");
        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.transaccionId()).isEqualTo("ch1");
        assertThat(intento.urlPago()).isEqualTo("https://banco.prueba/3ds");
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("en marcha sin URL: PENDIENTE sin URL, con el cobro registrado y el motivo del banco")
    void enMarchaSinUrl() {
        tarjetaExiste();
        cobroResponde(Resultado.EN_CURSO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo())
                .isEqualTo("Openpay está confirmando el pago con su banco. Espere unos minutos y vuelva a consultar.");
        IntentoPago intento = unicoIntento();
        assertThat(intento.transaccionId()).isEqualTo("ch1");
        assertThat(intento.urlPago()).isNull();
    }

    @Test
    @DisplayName("resultado incierto: nunca FALLIDO ni RECHAZADO; queda PENDIENTE con un cobro provisional y el reconciliador lo resuelve")
    void incierto() {
        tarjetaExiste();
        cobroResponde(Resultado.INCIERTO, null, null, null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo())
                .isEqualTo("Estamos confirmando el pago con Openpay. Espere unos minutos y vuelva a consultar.");
        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        // El cobro provisional es lo que deja a la confirmación y al reconciliador ocuparse del intento.
        assertThat(intento.tieneCobro()).isTrue();
        assertThat(intento.transaccionId()).isEqualTo("por-confirmar-" + intento.id());
        assertThat(intentos.buscarPendientesConCobro(AHORA.minus(Duration.ofDays(1)), AHORA.plusSeconds(1), 10))
                .containsExactly(intento);

        // Openpay sí había cobrado: al preguntarle por la referencia del intento, el pago se aplica una sola vez.
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        confirmador.confirmar(intento);
        confirmador.confirmar(intento);

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(publicador, times(1)).publicar(any());
    }

    @Test
    @DisplayName("incierto con el id del cobro: se reemplaza el provisional por ese id")
    void inciertoConId() {
        tarjetaExiste();
        cobroResponde(Resultado.INCIERTO, "ch9", null, null);

        pagar();

        assertThat(unicoIntento().transaccionId()).isEqualTo("ch9");
    }

    @Test
    @DisplayName("si la pasarela rechaza la solicitud (no se cobró nada): el intento queda FALLIDO y el error se propaga")
    void solicitudRechazada() {
        tarjetaExiste();
        when(tarjetas.cobrarConTarjeta(any(), any())).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(this::pagar).isInstanceOf(PasarelaNoDisponibleException.class);

        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intento.motivo()).isEqualTo("La pasarela no pudo crear el cobro");
    }

    // ---- Cobro provisional, carrera y fallos al aplicar la respuesta ----

    @Test
    @DisplayName("el cobro provisional queda registrado ANTES de llamar a la pasarela, en el mismo guardado del intento")
    void cobroProvisionalAntesDeLaLlamada() {
        tarjetaExiste();
        when(tarjetas.cobrarConTarjeta(any(), any())).thenAnswer(invocacion -> {
            // Como si el proceso muriera aquí: lo que hay en la base de datos ya es visible para el reconciliador.
            IntentoPago guardado = unicoIntento();
            assertThat(guardado.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
            assertThat(guardado.transaccionId()).isEqualTo("por-confirmar-" + guardado.id());
            assertThat(guardado.urlPago()).isNull();
            assertThat(intentos.guardados).isEqualTo(1);
            assertThat(intentos.buscarPendientesConCobro(AHORA.minus(Duration.ofDays(1)), AHORA.plusSeconds(1), 10))
                    .containsExactly(guardado);
            return new ResultadoCobroConTarjeta(Resultado.COMPLETADO, "ch1", null, null);
        });

        pagar();

        assertThat(unicoIntento().transaccionId()).isEqualTo("ch1");
    }

    @Test
    @DisplayName("el proceso murió tras el cobro: el intento queda con el cobro provisional y el reconciliador aplica el pago una sola vez")
    void caidaTrasElCobro() {
        tarjetaExiste();
        when(tarjetas.cobrarConTarjeta(any(), any())).thenThrow(new Error("el proceso murió"));

        assertThatThrownBy(this::pagar).isInstanceOf(Error.class);

        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.tieneCobro()).isTrue();
        when(pasarela.consultarCobro(intento.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
        confirmador.confirmar(intento);
        confirmador.confirmar(intento);

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        verify(publicador, times(1)).publicar(any());
    }

    @Test
    @DisplayName("la confirmación aprueba el intento mientras el cobro está en vuelo: la petición no cambia nada y responde APROBADO")
    void laConfirmacionGanaLaCarrera() {
        tarjetaExiste();
        when(tarjetas.cobrarConTarjeta(any(), any())).thenAnswer(invocacion -> {
            IntentoPago enVuelo = unicoIntento();
            when(pasarela.consultarCobro(enVuelo.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));
            assertThat(confirmador.confirmar(enVuelo).pago().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
            return new ResultadoCobroConTarjeta(Resultado.COMPLETADO, "ch1", null, null);
        });

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        // La petición no tocó nada: el cobro sigue siendo el provisional con el que lo aprobó la confirmación.
        assertThat(intento.transaccionId()).isEqualTo("por-confirmar-" + intento.id());
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(creditos, times(1)).guardar(credito);
        verify(publicador, times(1)).publicar(any());
        assertThat(intentos.bloqueos).isEqualTo(2);
    }

    @Test
    @DisplayName("si falla al aplicar la respuesta: el intento NO se marca FALLIDO, conserva su cobro provisional y se responde «Estamos confirmando…»")
    void falloAlAplicarLaRespuesta() {
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);
        intentos.alBloquear = () -> {
            throw new IllegalStateException("la base de datos falló");
        };

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo())
                .isEqualTo("Estamos confirmando el pago con Openpay. Espere unos minutos y vuelva a consultar.");
        IntentoPago intento = unicoIntento();
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.transaccionId()).isEqualTo("por-confirmar-" + intento.id());
        assertThat(intentos.guardados).isEqualTo(1);
        assertThat(credito.cuotas().get(0).estaPagada()).isFalse();
        verify(publicador, never()).publicar(any());
    }

    @Test
    @DisplayName("una segunda petición de la cuota con el cobro en vuelo confirma el intento y responde 200 PENDIENTE; nunca crea un segundo cobro")
    void segundaPeticionConElCobroEnVuelo() {
        Instant creado = AHORA.minusSeconds(5);
        IntentoPago enVuelo = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                MetodoPagoIntento.TARJETA_GUARDADA, creado);
        enVuelo.registrarCobroDeTarjeta(PagarConTarjetaService.PREFIJO_COBRO + enVuelo.id(), null, creado);
        intentos.guardar(enVuelo);
        // Openpay todavía no ve ningún cobro para la referencia.
        when(pasarela.consultarCobro(enVuelo.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_CONFIRMANDO_TARJETA);
        assertThat(intentos.intentos).hasSize(1);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("si la pasarela rechaza la solicitud y la confirmación ya aprobó el intento, no se pisa: no queda FALLIDO")
    void solicitudRechazadaPeroYaResuelto() {
        tarjetaExiste();
        when(tarjetas.cobrarConTarjeta(any(), any())).thenAnswer(invocacion -> {
            unicoIntento().aprobar(AHORA);
            throw new PasarelaNoDisponibleException();
        });

        assertThatThrownBy(this::pagar).isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(unicoIntento().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
    }

    // ---- Tarjeta, cliente y crédito ----

    @Test
    @DisplayName("tarjeta que no es del cliente: 404 TARJETA_NO_ENCONTRADA, sin crear el intento ni cobrar")
    void tarjetaNoEncontrada() {
        when(tarjetas.buscarTarjeta(CLIENTE_PASARELA, TARJETA)).thenReturn(Optional.empty());

        assertThatThrownBy(this::pagar).isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA);

        assertThat(intentos.intentos).isEmpty();
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("cliente sin cuenta en la pasarela: 404 TARJETA_NO_ENCONTRADA sin llamar a la pasarela")
    void sinClienteEnLaPasarela() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());

        assertThatThrownBy(this::pagar).isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA);

        verify(tarjetas, never()).buscarTarjeta(any(), any());
        assertThat(intentos.intentos).isEmpty();
    }

    @Test
    @DisplayName("crédito de otro cliente: 404 CREDITO_NO_ENCONTRADO sin tocar la pasarela")
    void creditoAjeno() {
        assertThatThrownBy(() -> servicio.pagar(credito.id(), new ClienteId("OTRO"), 1, TARJETA, SESION))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);

        verifyNoInteractions(clientes, tarjetas);
    }

    @Test
    @DisplayName("cuota fuera de orden: se rechaza antes de tocar la pasarela")
    void cuotaFueraDeOrden() {
        assertThatThrownBy(() -> servicio.pagar(credito.id(), CLIENTE, 3, TARJETA, SESION))
                .isInstanceOf(CrediYaException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_FUERA_DE_ORDEN);

        verifyNoInteractions(clientes, tarjetas);
    }

    @Test
    @DisplayName("tarjetas no disponibles: el caso de uso deshabilitado responde 409 TARJETAS_NO_DISPONIBLES")
    void noDisponibles() {
        assertThatThrownBy(() -> TarjetasDeshabilitadoService.pagar()
                .pagar(credito.id(), CLIENTE, 1, TARJETA, SESION))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETAS_NO_DISPONIBLES);
    }

    // ---- Intento pendiente de la cuota ----

    @Test
    @DisplayName("página abierta que la pasarela cierra: el intento viejo queda RECHAZADO y la tarjeta se cobra una vez en un intento nuevo")
    void paginaAbiertaSeCierraYSeCobra() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        when(pasarela.cerrarPagina("chk1")).thenReturn(true);
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pago.intentoId()).isNotEqualTo(pagina.id());
        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pagina.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_PAGINA_CERRADA);
        assertThat(intentos.intentos).hasSize(2);
        verify(tarjetas, times(1)).cobrarConTarjeta(any(), any());
        verify(publicador, times(1)).publicar(any());
        // Primera consulta, cierre, segunda consulta y solo entonces el cobro.
        InOrder orden = inOrder(pasarela, tarjetas);
        orden.verify(pasarela).consultarCobro(pagina.id());
        orden.verify(pasarela).cerrarPagina("chk1");
        orden.verify(pasarela).consultarCobro(pagina.id());
        orden.verify(tarjetas).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("página abierta cuyo último intento con tarjeta falló (PENDIENTE con motivo): también se cierra")
    void paginaConUnFalloSeCierra() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id()))
                .thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, "Fondos insuficientes"));
        when(pasarela.cerrarPagina("chk1")).thenReturn(true);
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(pagina.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_PAGINA_CERRADA);
    }

    @Test
    @DisplayName("la pasarela no permite cerrar la página y no hay cobros: 409 PAGINA_DE_PAGO_ABIERTA sin cobrar la tarjeta")
    void paginaQueNoSePuedeCerrar() {
        // Creado hace 10 minutos (17:50 en Bogotá) y con una vigencia de 60: la página vence a las 18:50.
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        when(pasarela.cerrarPagina("chk1")).thenReturn(false);

        assertThatThrownBy(this::pagar).isInstanceOf(ConflictoDeEstadoException.class)
                .hasMessage("Openpay no permitió cerrar la página de pago que esta cuota tiene abierta. Elija «Otro "
                        + "medio de pago» para terminar el pago allí, o intente de nuevo después del 21 de diciembre "
                        + "a las 6:50 p. m.")
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGINA_DE_PAGO_ABIERTA);

        verify(tarjetas, never()).buscarTarjeta(any(), any());
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
    }

    @Test
    @DisplayName("un pago que entró antes del cierre (APROBADO): se devuelve ese pago y la tarjeta no se cobra")
    void pagoAprobadoAlCerrar() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null),
                new ResultadoCobro(EstadoCobro.APROBADO, null));
        when(pasarela.cerrarPagina("chk1")).thenReturn(false);

        PagoEnLinea pago = pagar();

        assertThat(pago.intentoId()).isEqualTo(pagina.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(credito.cuotas().get(0).estaPagada()).isTrue();
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
        verify(publicador, times(1)).publicar(any());
    }

    @Test
    @DisplayName("un pago en marcha que aparece al cerrar (EN_PROCESO): se devuelve sin URL y la tarjeta no se cobra")
    void pagoEnMarchaAlCerrar() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null),
                new ResultadoCobro(EstadoCobro.EN_PROCESO, null));
        when(pasarela.cerrarPagina("chk1")).thenReturn(true);

        PagoEnLinea pago = pagar();

        assertThat(pago.intentoId()).isEqualTo(pagina.id());
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("la pasarela falla al cerrar la página: se propaga el error, el intento sigue PENDIENTE y no se cobra")
    void falloAlCerrarLaPagina() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        when(pasarela.cerrarPagina("chk1")).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(this::pagar).isInstanceOf(PasarelaNoDisponibleException.class);

        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intentos.intentos).hasSize(1);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("la cuota se pagó mientras se cerraba la página: 409 CUOTA_YA_PAGADA y la tarjeta no se cobra")
    void cuotaPagadaMientrasSeCerraba() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        // Lo que devolverá la siguiente lectura: el mismo crédito, con la cuota pagada por otra petición. Es otro
        // objeto a propósito, para que solo una segunda lectura lo vea.
        Credito pagado = Credito.desembolsar(credito.id(), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), CUOTA,
                Instant.parse("2026-12-01T10:00:00Z"));
        pagado.aplicarPago(1, AHORA);
        when(pasarela.cerrarPagina("chk1")).thenAnswer(invocacion -> {
            when(creditos.buscarPorId(credito.id())).thenReturn(Optional.of(pagado));
            return true;
        });
        tarjetaExiste();

        assertThatThrownBy(this::pagar).isInstanceOf(CrediYaException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_YA_PAGADA);

        assertThat(intentos.intentos).hasSize(1);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("3D Secure pendiente de un pago anterior con tarjeta: no hay página que bloquee; se responde en marcha sin URL")
    void tresDSecurePendienteDeUnPagoConTarjeta() {
        Instant creado = AHORA.minus(Duration.ofMinutes(5));
        IntentoPago anterior = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                MetodoPagoIntento.TARJETA_GUARDADA, creado);
        anterior.registrarCobroDeTarjeta("ch1", "https://banco.prueba/3ds", creado);
        intentos.guardar(anterior);
        // Openpay aún no muestra ningún cobro para la referencia: no hay motivo de fallo.
        when(pasarela.consultarCobro(anterior.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isEqualTo(AplicarResultadoCobroService.MOTIVO_CONFIRMANDO_TARJETA);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("pago en marcha sin URL: se devuelve PENDIENTE sin URL y no se cobra otra vez")
    void pagoEnMarcha() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.EN_PROCESO, null));

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(pago.urlPago()).isNull();
        assertThat(pago.motivo()).isNotBlank();
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("intento ya pagado: se devuelve APROBADO sin buscar la tarjeta ni cobrar")
    void yaAprobado() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.APROBADO, null));

        PagoEnLinea pago = pagar();

        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        verify(tarjetas, never()).buscarTarjeta(any(), any());
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("intento rechazado por la pasarela: se sigue con un intento nuevo y se cobra")
    void intentoRechazadoSeReemplaza() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(10));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.RECHAZADO, "revertido"));
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intentos.intentos).hasSize(2);
    }

    @Test
    @DisplayName("página vencida (más vieja que la vigencia): se cierra y se sigue con la tarjeta")
    void paginaVencidaSeReemplaza() {
        IntentoPago pagina = intentoDePagina(Duration.ofMinutes(90));
        when(pasarela.consultarCobro(pagina.id())).thenReturn(new ResultadoCobro(EstadoCobro.PENDIENTE, null));
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(pagina.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
    }

    @Test
    @DisplayName("intento reciente sin cobro: 409 PAGO_EN_CURSO, sin tocarlo ni llamar a la pasarela")
    void intentoRecienteSinCobro() {
        IntentoPago enVuelo = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                MetodoPagoIntento.TARJETA_GUARDADA, AHORA.minusSeconds(5));
        intentos.guardar(enVuelo);

        assertThatThrownBy(this::pagar).isInstanceOf(ConflictoDeEstadoException.class)
                .hasMessage(IntentosPendientes.MENSAJE_PAGO_EN_CURSO)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGO_EN_CURSO);

        assertThat(enVuelo.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        verifyNoInteractions(pasarela);
        verify(tarjetas, never()).cobrarConTarjeta(any(), any());
    }

    @Test
    @DisplayName("intento viejo sin cobro: se marca FALLIDO y se sigue con uno nuevo")
    void intentoViejoSinCobro() {
        IntentoPago huerfano = IntentoPago.iniciar(IntentoPagoId.nuevo(), credito.id(), CLIENTE, 1, CUOTA, "openpay",
                MetodoPagoIntento.TARJETA_GUARDADA, AHORA.minusSeconds(300));
        intentos.guardar(huerfano);
        tarjetaExiste();
        cobroResponde(Resultado.COMPLETADO, "ch1", null, null);

        PagoEnLinea pago = pagar();

        assertThat(huerfano.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(pago.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intentos.intentos).hasSize(2);
    }
}
