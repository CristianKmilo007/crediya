package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase.Comando;
import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase.Resultado;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase.PaginaMovimientos;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase.PagoRealizado;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.EventosProcesadosPort;
import co.crediya.cartera.application.port.out.IdempotenciaPagoPort;
import co.crediya.cartera.application.port.out.MovimientoQueryPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoDesembolsado;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.EventoCredito;
import co.crediya.cartera.domain.Movimiento;
import co.crediya.cartera.domain.PagoAplicado;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import co.crediya.cartera.domain.TipoMovimiento;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas de los casos de uso con Mockito: los puertos de salida son dobles de prueba, de modo que se verifica
 * solo la orquestación (sin base de datos, sin Spring). Es como probar un servicio de NestJS con proveedores
 * simulados ("mock providers").
 */
@ExtendWith(MockitoExtension.class)
class CasosDeUsoTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final TasaInteres TASA = TasaInteres.deTexto("24.50");
    private static final Dinero MONTO = Dinero.pesos(10_000_000);
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    @Mock
    CreditoRepositoryPort repositorio;
    @Mock
    MovimientoQueryPort movimientos;
    @Mock
    PublicadorEventosPort publicador;
    @Mock
    EventosProcesadosPort procesados;
    @Mock
    IdempotenciaPagoPort idempotencia;

    private static Credito credito(ClienteId cliente) {
        Credito credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), cliente, MONTO,
                12, TASA, CUOTA, Instant.parse("2026-12-01T10:00:00Z"));
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        return credito;
    }

    private static Comando comando(UUID eventoId, SolicitudId solicitud) {
        return new Comando(eventoId, solicitud, CLIENTE, MONTO, 12, TASA, CUOTA);
    }

    // ---- Desembolsar ----

    @Test
    @DisplayName("desembolsar: crea el crédito, lo guarda y publica credito.desembolsado")
    void desembolsa() {
        UUID eventoId = UUID.randomUUID();
        SolicitudId solicitud = new SolicitudId(UUID.randomUUID());
        when(procesados.registrar(eventoId, AHORA)).thenReturn(true);
        when(repositorio.existePorSolicitud(solicitud)).thenReturn(false);
        var servicio = new DesembolsarCreditoService(repositorio, procesados, publicador, RELOJ);

        Resultado resultado = servicio.desembolsar(comando(eventoId, solicitud));

        assertThat(resultado).isEqualTo(Resultado.DESEMBOLSADO);
        ArgumentCaptor<Credito> guardado = ArgumentCaptor.forClass(Credito.class);
        verify(repositorio).guardar(guardado.capture());
        assertThat(guardado.getValue().solicitudId()).isEqualTo(solicitud);
        assertThat(guardado.getValue().cuotas()).hasSize(12);
        assertThat(guardado.getValue().desembolsadoEn()).isEqualTo(AHORA);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventoCredito>> eventos = ArgumentCaptor.forClass(List.class);
        verify(publicador).publicar(eventos.capture());
        assertThat(eventos.getValue()).singleElement().isInstanceOf(CreditoDesembolsado.class);
    }

    @Test
    @DisplayName("desembolsar: un evento repetido (mismo eventoId) se ignora sin tocar nada más")
    void ignoraEventoRepetido() {
        UUID eventoId = UUID.randomUUID();
        when(procesados.registrar(eventoId, AHORA)).thenReturn(false);
        var servicio = new DesembolsarCreditoService(repositorio, procesados, publicador, RELOJ);

        Resultado resultado = servicio.desembolsar(comando(eventoId, new SolicitudId(UUID.randomUUID())));

        assertThat(resultado).isEqualTo(Resultado.EVENTO_YA_PROCESADO);
        verifyNoInteractions(repositorio, publicador);
    }

    @Test
    @DisplayName("desembolsar: otra aprobación de una solicitud que ya tiene crédito se ignora")
    void ignoraSolicitudYaDesembolsada() {
        UUID eventoId = UUID.randomUUID();
        SolicitudId solicitud = new SolicitudId(UUID.randomUUID());
        when(procesados.registrar(eventoId, AHORA)).thenReturn(true);
        when(repositorio.existePorSolicitud(solicitud)).thenReturn(true);
        var servicio = new DesembolsarCreditoService(repositorio, procesados, publicador, RELOJ);

        Resultado resultado = servicio.desembolsar(comando(eventoId, solicitud));

        assertThat(resultado).isEqualTo(Resultado.SOLICITUD_YA_DESEMBOLSADA);
        verify(repositorio, never()).guardar(any());
        verifyNoInteractions(publicador);
    }

    // ---- Consultas ----

    @Test
    @DisplayName("obtener: devuelve el crédito propio y responde 404 para el de otro cliente o inexistente")
    void obtieneSoloElPropio() {
        Credito ajeno = credito(new ClienteId("CLI-002"));
        Credito propio = credito(CLIENTE);
        when(repositorio.buscarPorId(ajeno.id())).thenReturn(Optional.of(ajeno));
        when(repositorio.buscarPorId(propio.id())).thenReturn(Optional.of(propio));
        CreditoId inexistente = CreditoId.nuevo();
        when(repositorio.buscarPorId(inexistente)).thenReturn(Optional.empty());
        var servicio = new ObtenerCreditoService(repositorio);

        assertThat(servicio.obtener(propio.id(), CLIENTE)).isSameAs(propio);
        for (CreditoId id : List.of(ajeno.id(), inexistente)) {
            assertThatThrownBy(() -> servicio.obtener(id, CLIENTE))
                    .isInstanceOf(RecursoNoEncontradoException.class)
                    .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CREDITO_NO_ENCONTRADO);
        }
    }

    @Test
    @DisplayName("listar mis créditos: delega en el repositorio")
    void listaMisCreditos() {
        Credito credito = credito(CLIENTE);
        when(repositorio.buscarPorCliente(CLIENTE)).thenReturn(List.of(credito));

        assertThat(new ListarMisCreditosService(repositorio).listar(CLIENTE)).containsExactly(credito);
    }

    private static Movimiento movimiento(int segundos) {
        return new Movimiento(UUID.randomUUID(), TipoMovimiento.PAGO, CUOTA, MONTO, AHORA.minusSeconds(segundos), 1);
    }

    @Test
    @DisplayName("movimientos: pide limite + 1 filas; si sobra una hay más páginas y el cursor es el último devuelto")
    void paginaConMas() {
        CreditoId id = CreditoId.nuevo();
        when(repositorio.existeDeCliente(id, CLIENTE)).thenReturn(true);
        Movimiento a = movimiento(1);
        Movimiento b = movimiento(2);
        Movimiento c = movimiento(3);
        when(movimientos.buscar(id, null, 3)).thenReturn(List.of(a, b, c));

        PaginaMovimientos pagina = new ListarMovimientosService(repositorio, movimientos).listar(id, CLIENTE, null, 2);

        assertThat(pagina.items()).containsExactly(a, b);
        assertThat(pagina.siguienteCursor()).isEqualTo(b.ocurridoEn());
    }

    @Test
    @DisplayName("movimientos: en la última página el cursor es nulo")
    void ultimaPagina() {
        CreditoId id = CreditoId.nuevo();
        Instant antesDe = AHORA.minusSeconds(10);
        when(repositorio.existeDeCliente(id, CLIENTE)).thenReturn(true);
        Movimiento a = movimiento(11);
        when(movimientos.buscar(id, antesDe, 3)).thenReturn(List.of(a));

        PaginaMovimientos pagina = new ListarMovimientosService(repositorio, movimientos).listar(id, CLIENTE, antesDe, 2);

        assertThat(pagina.items()).containsExactly(a);
        assertThat(pagina.siguienteCursor()).isNull();
    }

    @Test
    @DisplayName("movimientos: de un crédito ajeno responde 404 y no consulta el historial")
    void movimientosDeCreditoAjeno() {
        CreditoId id = CreditoId.nuevo();
        when(repositorio.existeDeCliente(id, CLIENTE)).thenReturn(false);

        assertThatThrownBy(() -> new ListarMovimientosService(repositorio, movimientos).listar(id, CLIENTE, null, 20))
                .isInstanceOf(RecursoNoEncontradoException.class);
        verifyNoInteractions(movimientos);
    }

    // ---- Pagar ----

    private PagarCuotaService pagador() {
        return new PagarCuotaService(idempotencia, new AplicarPagoService(repositorio, publicador, RELOJ));
    }

    @Test
    @DisplayName("pagar: reserva la llave, aplica el pago, guarda y publica pago.aplicado")
    void pagaUnaCuota() {
        Credito credito = credito(CLIENTE);
        when(idempotencia.reservar(CLIENTE, "llave-1")).thenReturn(true);
        when(repositorio.buscarPorId(credito.id())).thenReturn(Optional.of(credito));

        PagoRealizado pago = pagador().pagar(credito.id(), CLIENTE, 1, "llave-1");

        assertThat(pago.numeroCuota()).isEqualTo(1);
        assertThat(pago.valor()).isEqualTo(CUOTA);
        assertThat(pago.pagadoEn()).isEqualTo(AHORA);
        assertThat(pago.estadoCredito()).isEqualTo(EstadoCredito.VIGENTE);
        assertThat(pago.saldoPendiente()).isEqualTo(credito.saldoPendiente());
        var orden = inOrder(idempotencia, repositorio, publicador);
        orden.verify(idempotencia).reservar(CLIENTE, "llave-1");
        orden.verify(repositorio).guardar(credito);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventoCredito>> eventos = ArgumentCaptor.forClass(List.class);
        orden.verify(publicador).publicar(eventos.capture());
        assertThat(eventos.getValue()).singleElement().isInstanceOf(PagoAplicado.class);
        verify(idempotencia, never()).liberar(any(), any());
    }

    @Test
    @DisplayName("pagar: una llave ya reservada responde 409 PAGO_DUPLICADO sin tocar el crédito")
    void llaveDuplicada() {
        when(idempotencia.reservar(CLIENTE, "llave-1")).thenReturn(false);

        assertThatThrownBy(() -> pagador().pagar(CreditoId.nuevo(), CLIENTE, 1, "llave-1"))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGO_DUPLICADO);
        verifyNoInteractions(repositorio, publicador);
        verify(idempotencia, never()).liberar(any(), any());
    }

    @Test
    @DisplayName("pagar: la llave se reserva por cliente; la misma llave de otro cliente no es un duplicado")
    void llaveReservadaPorCliente() {
        ClienteId otro = new ClienteId("CLI-002");
        Credito delOtro = credito(otro);
        when(idempotencia.reservar(CLIENTE, "pago-1")).thenReturn(false);
        when(idempotencia.reservar(otro, "pago-1")).thenReturn(true);
        when(repositorio.buscarPorId(delOtro.id())).thenReturn(Optional.of(delOtro));

        // El cliente 1 ya usó "pago-1": su repetición es un duplicado.
        assertThatThrownBy(() -> pagador().pagar(CreditoId.nuevo(), CLIENTE, 1, "pago-1"))
                .isInstanceOf(ConflictoDeEstadoException.class);
        // El cliente 2 usa el mismo texto y paga sin problema.
        assertThat(pagador().pagar(delOtro.id(), otro, 1, "pago-1").numeroCuota()).isEqualTo(1);
        verify(idempotencia, never()).liberar(any(), any());
    }

    @Test
    @DisplayName("pagar: si falla una regla de negocio libera la llave para poder reintentar")
    void liberaLaLlaveSiFallaUnaRegla() {
        Credito credito = credito(CLIENTE);
        when(idempotencia.reservar(CLIENTE, "llave-3")).thenReturn(true);
        when(repositorio.buscarPorId(credito.id())).thenReturn(Optional.of(credito));

        assertThatThrownBy(() -> pagador().pagar(credito.id(), CLIENTE, 3, "llave-3"))
                .isInstanceOf(ReglaDeNegocioException.class);

        verify(idempotencia).liberar(CLIENTE, "llave-3");
        verify(repositorio, never()).guardar(any());
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("pagar: si falla al guardar (conflicto de concurrencia) libera la llave")
    void liberaLaLlaveSiFallaAlGuardar() {
        Credito credito = credito(CLIENTE);
        when(idempotencia.reservar(CLIENTE, "llave-4")).thenReturn(true);
        when(repositorio.buscarPorId(credito.id())).thenReturn(Optional.of(credito));
        when(repositorio.guardar(any())).thenThrow(new IllegalStateException("conflicto simulado"));

        assertThatThrownBy(() -> pagador().pagar(credito.id(), CLIENTE, 1, "llave-4"))
                .isInstanceOf(IllegalStateException.class);

        verify(idempotencia).liberar(CLIENTE, "llave-4");
    }

    @Test
    @DisplayName("pagar: el crédito de otro cliente responde 404 y libera la llave")
    void pagarCreditoAjeno() {
        Credito ajeno = credito(new ClienteId("CLI-002"));
        when(idempotencia.reservar(CLIENTE, "llave-5")).thenReturn(true);
        when(repositorio.buscarPorId(ajeno.id())).thenReturn(Optional.of(ajeno));

        assertThatThrownBy(() -> pagador().pagar(ajeno.id(), CLIENTE, 1, "llave-5"))
                .isInstanceOf(RecursoNoEncontradoException.class);

        verify(idempotencia).liberar(CLIENTE, "llave-5");
        verify(repositorio, never()).guardar(any());
        assertThat(ajeno.cuotasPagadas()).isZero();
        verify(movimientos, never()).buscar(any(), any(), anyInt());
    }
}
