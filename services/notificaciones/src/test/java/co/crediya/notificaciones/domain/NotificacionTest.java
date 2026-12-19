package co.crediya.notificaciones.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pruebas del texto de cada notificación, del formato del dinero y de la validación de los datos. */
class NotificacionTest {

    private static final UUID EVENTO = UUID.randomUUID();
    private static final Instant CUANDO = Instant.parse("2026-12-17T10:00:00Z");
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");

    private static Dinero dinero(String valor) {
        return new Dinero(new BigDecimal(valor));
    }

    // ---- Texto de cada tipo ----

    @Test
    @DisplayName("solicitud aprobada: monto y cuota con formato colombiano, tratando al cliente de usted")
    void solicitudAprobada() {
        Notificacion n = Notificacion.solicitudAprobada(EVENTO, CUANDO, CLIENTE, dinero("10000000"), dinero("512345.67"));

        assertThat(n.mensaje())
                .isEqualTo("Su solicitud de crédito por $10.000.000,00 fue aprobada. Cuota mensual: $512.345,67.");
        assertThat(n.tipo()).isEqualTo(TipoNotificacion.SOLICITUD_APROBADA);
        assertThat(n.clienteId()).isEqualTo(CLIENTE);
        assertThat(n.eventoId()).isEqualTo(EVENTO);
        assertThat(n.ocurridoEn()).isEqualTo(CUANDO);
        assertThat(n.id()).isNotNull();
    }

    @Test
    @DisplayName("solicitud rechazada: incluye el motivo sin espacios sobrantes")
    void solicitudRechazada() {
        Notificacion n = Notificacion.solicitudRechazada(EVENTO, CUANDO, CLIENTE, "  Ingresos insuficientes  ");

        assertThat(n.mensaje()).isEqualTo("Su solicitud de crédito fue rechazada. Motivo: Ingresos insuficientes");
        assertThat(n.tipo()).isEqualTo(TipoNotificacion.SOLICITUD_RECHAZADA);
    }

    @Test
    @DisplayName("crédito desembolsado: monto con formato colombiano")
    void creditoDesembolsado() {
        Notificacion n = Notificacion.creditoDesembolsado(EVENTO, CUANDO, CLIENTE, dinero("5000000.5"));

        assertThat(n.mensaje()).isEqualTo("Su crédito por $5.000.000,50 fue desembolsado.");
        assertThat(n.tipo()).isEqualTo(TipoNotificacion.CREDITO_DESEMBOLSADO);
    }

    @Test
    @DisplayName("pago aplicado: cuota, valor y saldo pendiente")
    void pagoAplicado() {
        Notificacion n = Notificacion.pagoAplicado(EVENTO, CUANDO, CLIENTE, 3, dinero("936496.68"),
                dinero("6000000"));

        assertThat(n.mensaje())
                .isEqualTo("Recibimos su pago de la cuota 3 por $936.496,68. Saldo pendiente: $6.000.000,00.");
        assertThat(n.tipo()).isEqualTo(TipoNotificacion.PAGO_APLICADO);
    }

    @Test
    @DisplayName("pago aplicado: un saldo pendiente de cero es válido (última cuota)")
    void saldoCero() {
        Notificacion n = Notificacion.pagoAplicado(EVENTO, CUANDO, CLIENTE, 12, dinero("936496.68"), dinero("0"));

        assertThat(n.mensaje()).endsWith("Saldo pendiente: $0,00.");
    }

    // ---- Formato del dinero ----

    @Test
    @DisplayName("el formato del dinero no depende de la configuración regional de la JVM")
    void formatoIndependienteDelLocale() {
        Locale original = Locale.getDefault();
        try {
            for (Locale otro : new Locale[] {Locale.US, Locale.GERMANY, Locale.FRANCE, Locale.forLanguageTag("es-CO")}) {
                Locale.setDefault(otro);
                assertThat(dinero("1234567.891").comoPesos()).as(otro.toString()).isEqualTo("$1.234.567,89");
            }
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("el formato del dinero: sin miles bajo 1.000, siempre dos decimales, redondeo bancario")
    void formatoDelDinero() {
        assertThat(dinero("0").comoPesos()).isEqualTo("$0,00");
        assertThat(dinero("7").comoPesos()).isEqualTo("$7,00");
        assertThat(dinero("999.99").comoPesos()).isEqualTo("$999,99");
        assertThat(dinero("1000").comoPesos()).isEqualTo("$1.000,00");
        assertThat(dinero("2.345").comoPesos()).isEqualTo("$2,34");
        assertThat(dinero("2.355").comoPesos()).isEqualTo("$2,36");
        assertThat(dinero("50000000").comoPesos()).isEqualTo("$50.000.000,00");
    }

    @Test
    @DisplayName("el dinero no puede ser negativo ni nulo")
    void dineroInvalido() {
        assertThatThrownBy(() -> dinero("-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Dinero(null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Validación ----

    @Test
    @DisplayName("el motivo de rechazo más largo que solicitudes acepta (500 caracteres) cabe en el mensaje")
    void motivoMaximo() {
        Notificacion n = Notificacion.solicitudRechazada(EVENTO, CUANDO, CLIENTE, "m".repeat(500));

        assertThat(n.mensaje().length()).isLessThanOrEqualTo(Notificacion.MENSAJE_MAXIMO);
    }

    @Test
    @DisplayName("un motivo vacío, en blanco o de más de 500 caracteres es inválido")
    void motivoInvalido() {
        for (String motivo : new String[] {null, "", "   ", "m".repeat(501)}) {
            assertThatThrownBy(() -> Notificacion.solicitudRechazada(EVENTO, CUANDO, CLIENTE, motivo))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("montos en cero o ausentes, y cuotas menores que 1, son inválidos")
    void datosInvalidos() {
        assertThatThrownBy(() -> Notificacion.solicitudAprobada(EVENTO, CUANDO, CLIENTE, dinero("0"), dinero("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.solicitudAprobada(EVENTO, CUANDO, CLIENTE, dinero("1"), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.creditoDesembolsado(EVENTO, CUANDO, CLIENTE, dinero("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.pagoAplicado(EVENTO, CUANDO, CLIENTE, 0, dinero("1"), dinero("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.pagoAplicado(EVENTO, CUANDO, CLIENTE, 1, dinero("0"), dinero("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.pagoAplicado(EVENTO, CUANDO, CLIENTE, 1, dinero("1"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("faltan el evento, el cliente o la fecha: inválido")
    void camposObligatorios() {
        assertThatThrownBy(() -> Notificacion.creditoDesembolsado(null, CUANDO, CLIENTE, dinero("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.creditoDesembolsado(EVENTO, null, CLIENTE, dinero("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Notificacion.creditoDesembolsado(EVENTO, CUANDO, null, dinero("1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("el identificador del cliente: obligatorio y de máximo 20 caracteres")
    void clienteId() {
        assertThat(new ClienteId("C".repeat(20)).valor()).hasSize(20);
        assertThatThrownBy(() -> new ClienteId("C".repeat(21))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClienteId("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClienteId(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
