package co.crediya.solicitudes.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.application.port.out.SolicitudRepositoryPort;
import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.CodigoError;
import co.crediya.solicitudes.domain.ConflictoDeEstadoException;
import co.crediya.solicitudes.domain.CrediYaException;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.EventoSolicitud;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.RecursoNoEncontradoException;
import co.crediya.solicitudes.domain.ReglaDeNegocioException;
import co.crediya.solicitudes.domain.Simulacion;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudAprobada;
import co.crediya.solicitudes.domain.SolicitudId;
import co.crediya.solicitudes.domain.SolicitudRechazada;
import co.crediya.solicitudes.domain.TasaInteres;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas de los casos de uso con Mockito: los puertos de salida son dobles de prueba, de modo que
 * se verifica solo la orquestación (sin base de datos, sin Spring). Es como probar un servicio de NestJS
 * con proveedores simulados ("mock providers").
 */
@ExtendWith(MockitoExtension.class)
class CasosDeUsoTest {

    private static final Instant AHORA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final TasaInteres TASA = TasaInteres.deTexto("24.50");
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    @Mock
    SolicitudRepositoryPort repositorio;
    @Mock
    TasaVigentePort tasaVigente;
    @Mock
    PublicadorEventosPort publicador;

    @BeforeEach
    void tasaPorDefecto() {
        org.mockito.Mockito.lenient().when(tasaVigente.obtener()).thenReturn(TASA);
    }

    private Solicitud pendiente(long ingresos) {
        return Solicitud.radicar(SolicitudId.nuevo(), CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12),
                Dinero.pesos(ingresos), TASA, Instant.parse("2026-12-16T09:00:00Z"));
    }

    @Test
    @DisplayName("simular calcula la cuota con la tasa vigente")
    void simular() {
        Simulacion simulacion = new SimularCreditoService(tasaVigente)
                .simular(Dinero.pesos(10_000_000), new PlazoMeses(12));

        assertThat(simulacion.cuotaMensual().valor()).isEqualByComparingTo("936496.68");
        assertThat(simulacion.tasa()).isEqualTo(TASA);
    }

    @Test
    @DisplayName("simular valida el rango del monto")
    void simularFueraDeRango() {
        SimularCreditoService servicio = new SimularCreditoService(tasaVigente);

        assertThatThrownBy(() -> servicio.simular(Dinero.pesos(100), new PlazoMeses(12)))
                .isInstanceOf(ReglaDeNegocioException.class);
    }

    @Test
    @DisplayName("radicar guarda una solicitud PENDIENTE con la hora del reloj y la tasa vigente")
    void radicar() {
        when(repositorio.guardar(any())).thenAnswer(inv -> inv.getArgument(0));

        Solicitud resultado = new RadicarSolicitudService(repositorio, tasaVigente, RELOJ)
                .radicar(CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12), Dinero.pesos(4_000_000));

        assertThat(resultado.estado()).isEqualTo(EstadoSolicitud.PENDIENTE);
        assertThat(resultado.creadaEn()).isEqualTo(AHORA);
        assertThat(resultado.tasa()).isEqualTo(TASA);
        assertThat(resultado.clienteId()).isEqualTo(CLIENTE);
        verify(repositorio).guardar(resultado);
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("radicar no guarda nada si el dominio rechaza la solicitud")
    void radicarFueraDeRango() {
        RadicarSolicitudService servicio = new RadicarSolicitudService(repositorio, tasaVigente, RELOJ);

        assertThatThrownBy(() -> servicio.radicar(CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(100),
                Dinero.pesos(4_000_000))).isInstanceOf(ReglaDeNegocioException.class);
        verify(repositorio, never()).guardar(any());
    }

    @Test
    @DisplayName("listar mis solicitudes delega en el repositorio")
    void listarMias() {
        List<Solicitud> esperadas = List.of(pendiente(4_000_000));
        when(repositorio.buscarPorCliente(CLIENTE)).thenReturn(esperadas);

        assertThat(new ListarMisSolicitudesService(repositorio).listar(CLIENTE)).isSameAs(esperadas);
    }

    @Test
    @DisplayName("listar por estado delega en el repositorio")
    void listarPorEstado() {
        List<Solicitud> esperadas = List.of(pendiente(4_000_000));
        when(repositorio.buscarPorEstado(EstadoSolicitud.PENDIENTE)).thenReturn(esperadas);

        assertThat(new ListarSolicitudesPorEstadoService(repositorio).listar(EstadoSolicitud.PENDIENTE))
                .isSameAs(esperadas);
    }

    @Test
    @DisplayName("aprobar guarda la solicitud y publica el evento solicitud aprobada")
    void aprobar() {
        Solicitud solicitud = pendiente(4_000_000);
        when(repositorio.buscarPorId(solicitud.id())).thenReturn(Optional.of(solicitud));
        when(repositorio.guardar(solicitud)).thenReturn(solicitud);

        Solicitud resultado = new AprobarSolicitudService(repositorio, publicador, RELOJ).aprobar(solicitud.id());

        assertThat(resultado.estado()).isEqualTo(EstadoSolicitud.APROBADA);
        assertThat(resultado.resueltaEn()).isEqualTo(AHORA);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventoSolicitud>> eventos = ArgumentCaptor.forClass(List.class);
        verify(publicador).publicar(eventos.capture());
        assertThat(eventos.getValue()).singleElement().isInstanceOf(SolicitudAprobada.class);
    }

    @Test
    @DisplayName("aprobar con capacidad de pago insuficiente no guarda ni publica")
    void aprobarSinCapacidad() {
        Solicitud solicitud = pendiente(3_000_000);
        when(repositorio.buscarPorId(solicitud.id())).thenReturn(Optional.of(solicitud));
        AprobarSolicitudService servicio = new AprobarSolicitudService(repositorio, publicador, RELOJ);

        assertThatThrownBy(() -> servicio.aprobar(solicitud.id()))
                .isInstanceOf(ReglaDeNegocioException.class)
                .satisfies(e -> assertThat(((CrediYaException) e).codigo())
                        .isEqualTo(CodigoError.CAPACIDAD_DE_PAGO_INSUFICIENTE));
        verify(repositorio, never()).guardar(any());
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("aprobar una solicitud inexistente lanza SOLICITUD_NO_ENCONTRADA")
    void aprobarInexistente() {
        SolicitudId id = SolicitudId.nuevo();
        when(repositorio.buscarPorId(id)).thenReturn(Optional.empty());
        AprobarSolicitudService servicio = new AprobarSolicitudService(repositorio, publicador, RELOJ);

        assertThatThrownBy(() -> servicio.aprobar(id)).isInstanceOf(RecursoNoEncontradoException.class);
        verifyNoInteractions(publicador);
    }

    @Test
    @DisplayName("rechazar guarda el motivo y publica el evento solicitud rechazada")
    void rechazar() {
        Solicitud solicitud = pendiente(4_000_000);
        when(repositorio.buscarPorId(solicitud.id())).thenReturn(Optional.of(solicitud));
        when(repositorio.guardar(solicitud)).thenReturn(solicitud);

        Solicitud resultado = new RechazarSolicitudService(repositorio, publicador, RELOJ)
                .rechazar(solicitud.id(), "Documentos incompletos");

        assertThat(resultado.estado()).isEqualTo(EstadoSolicitud.RECHAZADA);
        assertThat(resultado.motivoRechazo()).isEqualTo("Documentos incompletos");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventoSolicitud>> eventos = ArgumentCaptor.forClass(List.class);
        verify(publicador).publicar(eventos.capture());
        assertThat(eventos.getValue()).singleElement().isInstanceOfSatisfying(SolicitudRechazada.class,
                e -> assertThat(e.motivo()).isEqualTo("Documentos incompletos"));
    }

    @Test
    @DisplayName("rechazar una solicitud ya resuelta lanza ESTADO_INVALIDO y no publica")
    void rechazarYaResuelta() {
        Solicitud solicitud = pendiente(4_000_000);
        solicitud.aprobar(AHORA);
        solicitud.extraerEventos();
        when(repositorio.buscarPorId(solicitud.id())).thenReturn(Optional.of(solicitud));
        RechazarSolicitudService servicio = new RechazarSolicitudService(repositorio, publicador, RELOJ);

        assertThatThrownBy(() -> servicio.rechazar(solicitud.id(), "Tarde"))
                .isInstanceOf(ConflictoDeEstadoException.class);
        verify(repositorio, never()).guardar(any());
        verifyNoInteractions(publicador);
    }
}
