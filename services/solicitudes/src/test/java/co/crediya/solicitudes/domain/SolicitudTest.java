package co.crediya.solicitudes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Pruebas del agregado Solicitud: radicación, aprobación, rechazo y eventos de dominio. */
class SolicitudTest {

    private static final Instant RADICADA = Instant.parse("2026-12-17T10:00:00Z");
    private static final Instant RESUELTA = Instant.parse("2026-12-18T15:30:00Z");
    private static final TasaInteres TASA = TasaInteres.deTexto("24.50");
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    /** Solicitud de 10.000.000 a 12 meses: cuota 936.496,68. Con ingresos de 4.000.000 el límite es 1.200.000. */
    private static Solicitud solicitud(long ingresos) {
        return Solicitud.radicar(SolicitudId.nuevo(), CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12),
                Dinero.pesos(ingresos), TASA, RADICADA);
    }

    private static CodigoError codigoDe(Throwable error) {
        return ((CrediYaException) error).codigo();
    }

    @Nested
    class Radicar {

        @Test
        @DisplayName("nace PENDIENTE con la cuota calculada y la tasa congelada")
        void nacePendiente() {
            Solicitud s = solicitud(4_000_000);

            assertThat(s.estado()).isEqualTo(EstadoSolicitud.PENDIENTE);
            assertThat(s.cuotaMensual().valor()).isEqualByComparingTo("936496.68");
            assertThat(s.tasa()).isEqualTo(TASA);
            assertThat(s.creadaEn()).isEqualTo(RADICADA);
            assertThat(s.resueltaEn()).isNull();
            assertThat(s.motivoRechazo()).isNull();
            assertThat(s.extraerEventos()).isEmpty();
        }

        @Test
        @DisplayName("rechaza un monto fuera de rango con MONTO_FUERA_DE_RANGO")
        void montoFueraDeRango() {
            assertThatThrownBy(() -> Solicitud.radicar(SolicitudId.nuevo(), CLIENTE, Dinero.pesos(500_000),
                    new PlazoMeses(12), Dinero.pesos(4_000_000), TASA, RADICADA))
                    .isInstanceOf(ReglaDeNegocioException.class)
                    .satisfies(e -> assertThat(codigoDe(e)).isEqualTo(CodigoError.MONTO_FUERA_DE_RANGO));
        }

        @Test
        @DisplayName("rechaza un plazo fuera de rango con PLAZO_FUERA_DE_RANGO")
        void plazoFueraDeRango() {
            assertThatThrownBy(() -> Solicitud.radicar(SolicitudId.nuevo(), CLIENTE, Dinero.pesos(5_000_000),
                    new PlazoMeses(3), Dinero.pesos(4_000_000), TASA, RADICADA))
                    .isInstanceOf(ReglaDeNegocioException.class)
                    .satisfies(e -> assertThat(codigoDe(e)).isEqualTo(CodigoError.PLAZO_FUERA_DE_RANGO));
        }

        @Test
        @DisplayName("exige ingresos mayores que cero")
        void ingresosCero() {
            assertThatThrownBy(() -> solicitud(0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Aprobar {

        @Test
        @DisplayName("aprueba cuando la cuota es como máximo el 30 % de los ingresos y registra el evento")
        void apruebaYRegistraEvento() {
            Solicitud s = solicitud(4_000_000);

            s.aprobar(RESUELTA);

            assertThat(s.estado()).isEqualTo(EstadoSolicitud.APROBADA);
            assertThat(s.resueltaEn()).isEqualTo(RESUELTA);
            assertThat(s.extraerEventos()).singleElement().isInstanceOfSatisfying(SolicitudAprobada.class, e -> {
                assertThat(e.solicitudId()).isEqualTo(s.id());
                assertThat(e.clienteId()).isEqualTo(CLIENTE);
                assertThat(e.monto()).isEqualTo(Dinero.pesos(10_000_000));
                assertThat(e.plazo()).isEqualTo(new PlazoMeses(12));
                assertThat(e.tasa()).isEqualTo(TASA);
                assertThat(e.cuotaMensual()).isEqualTo(s.cuotaMensual());
                assertThat(e.ocurridoEn()).isEqualTo(RESUELTA);
            });
        }

        @Test
        @DisplayName("el límite del 30 % es inclusivo: ingresos de 3.121.655,60 permiten la cuota de 936.496,68")
        void limiteInclusivo() {
            // 936496.68 / 0.30 = 3121655.60 exactos: la cuota es exactamente el 30 % de los ingresos.
            Solicitud s = Solicitud.radicar(SolicitudId.nuevo(), CLIENTE, Dinero.pesos(10_000_000), new PlazoMeses(12),
                    new Dinero(new java.math.BigDecimal("3121655.60")), TASA, RADICADA);

            s.aprobar(RESUELTA);

            assertThat(s.estado()).isEqualTo(EstadoSolicitud.APROBADA);
        }

        @Test
        @DisplayName("rechaza con CAPACIDAD_DE_PAGO_INSUFICIENTE si la cuota supera el 30 %, y no cambia el estado")
        void capacidadInsuficiente() {
            Solicitud s = solicitud(3_000_000); // límite 900.000 < cuota 936.496,68

            assertThatThrownBy(() -> s.aprobar(RESUELTA))
                    .isInstanceOf(ReglaDeNegocioException.class)
                    .satisfies(e -> assertThat(codigoDe(e)).isEqualTo(CodigoError.CAPACIDAD_DE_PAGO_INSUFICIENTE));
            assertThat(s.estado()).isEqualTo(EstadoSolicitud.PENDIENTE);
            assertThat(s.extraerEventos()).isEmpty();
        }

        @Test
        @DisplayName("no se puede aprobar dos veces (ESTADO_INVALIDO)")
        void noSeApruebaDosVeces() {
            Solicitud s = solicitud(4_000_000);
            s.aprobar(RESUELTA);

            assertThatThrownBy(() -> s.aprobar(RESUELTA))
                    .isInstanceOf(ConflictoDeEstadoException.class)
                    .satisfies(e -> assertThat(codigoDe(e)).isEqualTo(CodigoError.ESTADO_INVALIDO));
        }
    }

    @Nested
    class Rechazar {

        @Test
        @DisplayName("rechaza con motivo y registra el evento")
        void rechazaYRegistraEvento() {
            Solicitud s = solicitud(4_000_000);

            s.rechazar("  Historial crediticio insuficiente ", RESUELTA);

            assertThat(s.estado()).isEqualTo(EstadoSolicitud.RECHAZADA);
            assertThat(s.motivoRechazo()).isEqualTo("Historial crediticio insuficiente");
            assertThat(s.resueltaEn()).isEqualTo(RESUELTA);
            assertThat(s.extraerEventos()).singleElement().isInstanceOfSatisfying(SolicitudRechazada.class, e -> {
                assertThat(e.solicitudId()).isEqualTo(s.id());
                assertThat(e.clienteId()).isEqualTo(CLIENTE);
                assertThat(e.motivo()).isEqualTo("Historial crediticio insuficiente");
                assertThat(e.ocurridoEn()).isEqualTo(RESUELTA);
            });
        }

        @Test
        @DisplayName("exige un motivo")
        void exigeMotivo() {
            Solicitud s = solicitud(4_000_000);

            assertThatThrownBy(() -> s.rechazar(" ", RESUELTA)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> s.rechazar(null, RESUELTA)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("solo se rechaza desde PENDIENTE")
        void soloDesdePendiente() {
            Solicitud aprobada = solicitud(4_000_000);
            aprobada.aprobar(RESUELTA);
            Solicitud rechazada = solicitud(4_000_000);
            rechazada.rechazar("Motivo", RESUELTA);

            assertThatThrownBy(() -> aprobada.rechazar("Motivo", RESUELTA))
                    .isInstanceOf(ConflictoDeEstadoException.class);
            assertThatThrownBy(() -> rechazada.rechazar("Otro motivo", RESUELTA))
                    .isInstanceOf(ConflictoDeEstadoException.class);
            assertThatThrownBy(() -> rechazada.aprobar(RESUELTA))
                    .isInstanceOf(ConflictoDeEstadoException.class);
        }
    }

    @Test
    @DisplayName("extraerEventos entrega los eventos una sola vez")
    void extraerEventosLosOlvida() {
        Solicitud s = solicitud(4_000_000);
        s.aprobar(RESUELTA);

        assertThat(s.extraerEventos()).hasSize(1);
        assertThat(s.extraerEventos()).isEmpty();
    }

    @Test
    @DisplayName("reconstituir devuelve el estado guardado sin registrar eventos")
    void reconstituir() {
        Solicitud original = solicitud(4_000_000);

        Solicitud copia = Solicitud.reconstituir(original.id(), CLIENTE, original.monto(), original.plazo(),
                original.ingresosMensuales(), original.tasa(), original.cuotaMensual(), RADICADA,
                EstadoSolicitud.APROBADA, null, RESUELTA);

        assertThat(copia.estado()).isEqualTo(EstadoSolicitud.APROBADA);
        assertThat(copia.extraerEventos()).isEmpty();
    }
}
