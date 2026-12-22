package co.crediya.cartera.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pruebas del {@link IntentoPago}: validaciones de creación, transiciones permitidas y prohibidas, idempotencia de
 * aprobar y rechazar, y límites de longitud. Son pruebas de Java puro: el "ahora" se pasa como parámetro.
 */
class IntentoPagoTest {

    private static final Instant T0 = Instant.parse("2026-12-21T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-21T10:05:00Z");
    private static final Instant T2 = Instant.parse("2026-12-21T10:10:00Z");

    private static IntentoPago nuevo() {
        return IntentoPago.iniciar(IntentoPagoId.nuevo(), CreditoId.nuevo(), new ClienteId("CLI-001"), 3,
                Dinero.pesos(936_497), "openpay", T0);
    }

    private static IntentoPago conCobro() {
        IntentoPago intento = nuevo();
        intento.registrarCobro("tr-123", "https://pasarela.test/pagar/tr-123", T1);
        return intento;
    }

    private static void assertConflicto(Throwable error) {
        assertThat(error).isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.INTENTO_PAGO_ESTADO_INVALIDO);
    }

    // ---- Creación ----

    @Test
    @DisplayName("iniciar crea un intento PENDIENTE sin cobro, con las dos marcas de tiempo iguales")
    void iniciaPendiente() {
        IntentoPago intento = nuevo();

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intento.tieneCobro()).isFalse();
        assertThat(intento.transaccionId()).isNull();
        assertThat(intento.urlPago()).isNull();
        assertThat(intento.motivo()).isNull();
        assertThat(intento.numeroCuota()).isEqualTo(3);
        assertThat(intento.valor()).isEqualTo(Dinero.pesos(936_497));
        assertThat(intento.pasarela()).isEqualTo("openpay");
        assertThat(intento.creadoEn()).isEqualTo(T0);
        assertThat(intento.actualizadoEn()).isEqualTo(T0);
    }

    @Test
    @DisplayName("iniciar rechaza datos obligatorios nulos, número de cuota menor que 1, valor cero y pasarela inválida")
    void validaCreacion() {
        IntentoPagoId id = IntentoPagoId.nuevo();
        CreditoId credito = CreditoId.nuevo();
        ClienteId cliente = new ClienteId("CLI-001");
        Dinero valor = Dinero.pesos(1000);

        assertThatThrownBy(() -> IntentoPago.iniciar(null, credito, cliente, 1, valor, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, null, cliente, 1, valor, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, null, 1, valor, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, null, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, valor, "openpay", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 0, valor, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("empieza en 1");
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, Dinero.CERO, "openpay", T0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mayor que cero");
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, valor, null, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, valor, "  ", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.iniciar(id, credito, cliente, 1, valor, "p".repeat(31), T0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("30");
    }

    @Test
    @DisplayName("la pasarela acepta exactamente 30 caracteres")
    void pasarelaEnElLimite() {
        IntentoPago intento = IntentoPago.iniciar(IntentoPagoId.nuevo(), CreditoId.nuevo(), new ClienteId("CLI-001"),
                1, Dinero.pesos(1000), "p".repeat(30), T0);

        assertThat(intento.pasarela()).hasSize(30);
    }

    @Test
    @DisplayName("reconstituir devuelve todos los campos tal como se guardaron y valida los límites")
    void reconstituye() {
        IntentoPagoId id = IntentoPagoId.nuevo();
        CreditoId credito = CreditoId.nuevo();
        IntentoPago intento = IntentoPago.reconstituir(id, credito, new ClienteId("CLI-009"), 5, Dinero.pesos(2500),
                "openpay", EstadoIntentoPago.RECHAZADO, "tr-9", "https://pasarela.test/9", "fondos insuficientes", T0,
                T2);

        assertThat(intento.id()).isEqualTo(id);
        assertThat(intento.creditoId()).isEqualTo(credito);
        assertThat(intento.clienteId()).isEqualTo(new ClienteId("CLI-009"));
        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(intento.transaccionId()).isEqualTo("tr-9");
        assertThat(intento.urlPago()).isEqualTo("https://pasarela.test/9");
        assertThat(intento.motivo()).isEqualTo("fondos insuficientes");
        assertThat(intento.tieneCobro()).isTrue();
        assertThat(intento.actualizadoEn()).isEqualTo(T2);
        assertThatThrownBy(() -> IntentoPago.reconstituir(id, credito, new ClienteId("CLI-009"), 5, Dinero.pesos(2500),
                "openpay", EstadoIntentoPago.PENDIENTE, "t".repeat(101), null, null, T0, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IntentoPago.reconstituir(id, credito, new ClienteId("CLI-009"), 5, Dinero.pesos(2500),
                "openpay", null, null, null, null, T0, T0)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- registrarCobro ----

    @Test
    @DisplayName("registrarCobro guarda la transacción y la URL y actualiza la marca de tiempo")
    void registraCobro() {
        IntentoPago intento = nuevo();

        intento.registrarCobro("tr-123", "https://pasarela.test/pagar/tr-123", T1);

        assertThat(intento.tieneCobro()).isTrue();
        assertThat(intento.transaccionId()).isEqualTo("tr-123");
        assertThat(intento.urlPago()).isEqualTo("https://pasarela.test/pagar/tr-123");
        assertThat(intento.estaPendiente()).isTrue();
        assertThat(intento.actualizadoEn()).isEqualTo(T1);
        assertThat(intento.creadoEn()).isEqualTo(T0);
    }

    @Test
    @DisplayName("registrarCobro exige transacción y URL no vacías y respeta sus longitudes máximas")
    void validaCobro() {
        IntentoPago intento = nuevo();

        assertThatThrownBy(() -> intento.registrarCobro(null, "https://x", T1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> intento.registrarCobro(" ", "https://x", T1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> intento.registrarCobro("tr", null, T1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> intento.registrarCobro("tr", "", T1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> intento.registrarCobro("t".repeat(101), "https://x", T1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("100");
        assertThatThrownBy(() -> intento.registrarCobro("tr", "u".repeat(501), T1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("500");
        assertThat(intento.tieneCobro()).isFalse();
        assertThat(intento.actualizadoEn()).isEqualTo(T0);

        intento.registrarCobro("t".repeat(100), "u".repeat(500), T1);
        assertThat(intento.tieneCobro()).isTrue();
    }

    @Test
    @DisplayName("registrarCobro solo se permite una vez")
    void cobroUnaSolaVez() {
        IntentoPago intento = conCobro();

        assertThatThrownBy(() -> intento.registrarCobro("tr-999", "https://otra", T2))
                .satisfies(IntentoPagoTest::assertConflicto);
        assertThat(intento.transaccionId()).isEqualTo("tr-123");
        assertThat(intento.actualizadoEn()).isEqualTo(T1);
    }

    @Test
    @DisplayName("registrarCobro falla en cualquier estado distinto de PENDIENTE")
    void cobroSoloPendiente() {
        IntentoPago aprobado = nuevo();
        aprobado.aprobar(T1);
        IntentoPago rechazado = nuevo();
        rechazado.rechazar("x", T1);
        IntentoPago fallido = nuevo();
        fallido.marcarFallido("x", T1);

        for (IntentoPago intento : new IntentoPago[] {aprobado, rechazado, fallido}) {
            assertThatThrownBy(() -> intento.registrarCobro("tr", "https://x", T2))
                    .satisfies(IntentoPagoTest::assertConflicto);
            assertThat(intento.tieneCobro()).isFalse();
        }
    }

    // ---- aprobar ----

    @Test
    @DisplayName("aprobar pasa PENDIENTE a APROBADO, devuelve true y actualiza la marca de tiempo")
    void aprueba() {
        IntentoPago intento = conCobro();

        assertThat(intento.aprobar(T2)).isTrue();

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.estaPendiente()).isFalse();
        assertThat(intento.actualizadoEn()).isEqualTo(T2);
    }

    @Test
    @DisplayName("aprobar es idempotente: repetirlo devuelve false y no cambia nada")
    void apruebaDosVeces() {
        IntentoPago intento = conCobro();
        intento.aprobar(T1);

        assertThat(intento.aprobar(T2)).isFalse();

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.actualizadoEn()).isEqualTo(T1);
    }

    @Test
    @DisplayName("aprobar con motivo deja la nota, la trunca si es muy larga y no la cambia si ya estaba APROBADO")
    void apruebaConNota() {
        IntentoPago intento = conCobro();

        assertThat(intento.aprobar("Requiere reembolso manual", T2)).isTrue();

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(intento.motivo()).isEqualTo("Requiere reembolso manual");
        assertThat(intento.aprobar("Otra nota", T2.plusSeconds(5))).isFalse();
        assertThat(intento.motivo()).isEqualTo("Requiere reembolso manual");

        IntentoPago largo = conCobro();
        largo.aprobar("x".repeat(IntentoPago.MAX_MOTIVO + 50), T2);
        assertThat(largo.motivo()).hasSize(IntentoPago.MAX_MOTIVO);
    }

    @Test
    @DisplayName("aprobar sin motivo no deja nota")
    void apruebaSinNota() {
        IntentoPago intento = conCobro();

        intento.aprobar(T2);

        assertThat(intento.motivo()).isNull();
    }

    @Test
    @DisplayName("aprobar falla si el intento está RECHAZADO o FALLIDO")
    void aprobarProhibido() {
        IntentoPago rechazado = nuevo();
        rechazado.rechazar("x", T1);
        IntentoPago fallido = nuevo();
        fallido.marcarFallido("x", T1);

        assertThatThrownBy(() -> rechazado.aprobar(T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThatThrownBy(() -> fallido.aprobar(T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThat(rechazado.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(fallido.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
    }

    // ---- rechazar ----

    @Test
    @DisplayName("rechazar pasa PENDIENTE a RECHAZADO, guarda el motivo y actualiza la marca de tiempo")
    void rechaza() {
        IntentoPago intento = conCobro();

        assertThat(intento.rechazar("tarjeta declinada", T2)).isTrue();

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(intento.motivo()).isEqualTo("tarjeta declinada");
        assertThat(intento.actualizadoEn()).isEqualTo(T2);
    }

    @Test
    @DisplayName("rechazar acepta un motivo nulo")
    void rechazaSinMotivo() {
        IntentoPago intento = nuevo();

        assertThat(intento.rechazar(null, T1)).isTrue();

        assertThat(intento.motivo()).isNull();
    }

    @Test
    @DisplayName("rechazar es idempotente: repetirlo devuelve false y conserva el motivo y la marca de tiempo")
    void rechazaDosVeces() {
        IntentoPago intento = nuevo();
        intento.rechazar("primero", T1);

        assertThat(intento.rechazar("segundo", T2)).isFalse();

        assertThat(intento.motivo()).isEqualTo("primero");
        assertThat(intento.actualizadoEn()).isEqualTo(T1);
    }

    @Test
    @DisplayName("rechazar falla si el intento está APROBADO o FALLIDO")
    void rechazarProhibido() {
        IntentoPago aprobado = nuevo();
        aprobado.aprobar(T1);
        IntentoPago fallido = nuevo();
        fallido.marcarFallido("x", T1);

        assertThatThrownBy(() -> aprobado.rechazar("x", T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThatThrownBy(() -> fallido.rechazar("x", T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThat(aprobado.estado()).isEqualTo(EstadoIntentoPago.APROBADO);
        assertThat(fallido.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
    }

    @Test
    @DisplayName("un motivo de más de 255 caracteres se trunca en lugar de rechazarse")
    void truncaElMotivo() {
        IntentoPago rechazado = nuevo();
        IntentoPago fallido = nuevo();

        rechazado.rechazar("m".repeat(300), T1);
        fallido.marcarFallido("m".repeat(255), T1);

        assertThat(rechazado.motivo()).hasSize(255);
        assertThat(fallido.motivo()).hasSize(255);
    }

    // ---- marcarFallido ----

    @Test
    @DisplayName("marcarFallido pasa PENDIENTE a FALLIDO, guarda el motivo y actualiza la marca de tiempo")
    void marcaFallido() {
        IntentoPago intento = nuevo();

        intento.marcarFallido("pasarela no disponible", T1);

        assertThat(intento.estado()).isEqualTo(EstadoIntentoPago.FALLIDO);
        assertThat(intento.motivo()).isEqualTo("pasarela no disponible");
        assertThat(intento.actualizadoEn()).isEqualTo(T1);
    }

    @Test
    @DisplayName("marcarFallido falla en cualquier estado distinto de PENDIENTE, incluido FALLIDO")
    void fallidoProhibido() {
        IntentoPago aprobado = nuevo();
        aprobado.aprobar(T1);
        IntentoPago rechazado = nuevo();
        rechazado.rechazar("x", T1);
        IntentoPago fallido = nuevo();
        fallido.marcarFallido("x", T1);

        assertThatThrownBy(() -> aprobado.marcarFallido("y", T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThatThrownBy(() -> rechazado.marcarFallido("y", T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThatThrownBy(() -> fallido.marcarFallido("y", T2)).satisfies(IntentoPagoTest::assertConflicto);
        assertThat(fallido.motivo()).isEqualTo("x");
    }

    // ---- Reclamo de intentos abandonados ----

    @Test
    @DisplayName("puedeReclamarse: solo un pendiente sin cobro creado hace más que la espera")
    void puedeReclamarseSegunLaEdad() {
        Duration espera = Duration.ofSeconds(60);
        IntentoPago sinCobro = nuevo(); // creado en T0

        // Antes, justo en el límite (no es "anterior") y después de la espera.
        assertThat(sinCobro.puedeReclamarse(T0.plusSeconds(10), espera)).isFalse();
        assertThat(sinCobro.puedeReclamarse(T0.plusSeconds(60), espera)).isFalse();
        assertThat(sinCobro.puedeReclamarse(T0.plusSeconds(61), espera)).isTrue();
    }

    @Test
    @DisplayName("puedeReclamarse: nunca si ya tiene cobro o si dejó de estar pendiente, por antiguo que sea")
    void noSeReclamaConCobroNiFueraDePendiente() {
        Duration espera = Duration.ofSeconds(60);
        Instant muchoDespues = T0.plus(Duration.ofDays(1));
        IntentoPago aprobado = nuevo();
        aprobado.aprobar(T1);
        IntentoPago rechazado = nuevo();
        rechazado.rechazar("x", T1);
        IntentoPago fallido = nuevo();
        fallido.marcarFallido("x", T1);

        assertThat(conCobro().puedeReclamarse(muchoDespues, espera)).isFalse();
        assertThat(aprobado.puedeReclamarse(muchoDespues, espera)).isFalse();
        assertThat(rechazado.puedeReclamarse(muchoDespues, espera)).isFalse();
        assertThat(fallido.puedeReclamarse(muchoDespues, espera)).isFalse();
    }

    // ---- Actualizar el cobro ----

    @Test
    @DisplayName("actualizarCobro reemplaza el cobro registrado y fija la URL; sin URL la borra")
    void actualizaElCobro() {
        IntentoPago intento = nuevo();
        intento.registrarCobroDeTarjeta("provisional-1", null, T1);

        intento.actualizarCobro("ch-real", "https://banco.test/3ds", T2);

        assertThat(intento.transaccionId()).isEqualTo("ch-real");
        assertThat(intento.urlPago()).isEqualTo("https://banco.test/3ds");
        assertThat(intento.actualizadoEn()).isEqualTo(T2);
        assertThat(intento.estaPendiente()).isTrue();

        intento.actualizarCobro("ch-real-2", " ", T2);

        assertThat(intento.transaccionId()).isEqualTo("ch-real-2");
        assertThat(intento.urlPago()).isNull();
    }

    @Test
    @DisplayName("actualizarCobro exige un cobro ya registrado y un intento PENDIENTE")
    void actualizarCobroValidaElEstado() {
        IntentoPago sinCobro = nuevo();
        assertConflicto(org.assertj.core.api.Assertions.catchThrowable(
                () -> sinCobro.actualizarCobro("ch-1", null, T1)));

        IntentoPago aprobado = nuevo();
        aprobado.registrarCobroDeTarjeta("provisional-1", null, T1);
        aprobado.aprobar(T1);
        assertConflicto(org.assertj.core.api.Assertions.catchThrowable(
                () -> aprobado.actualizarCobro("ch-1", null, T2)));
        assertThat(aprobado.transaccionId()).isEqualTo("provisional-1");

        assertThatThrownBy(() -> conCobro().actualizarCobro(" ", null, T2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conCobro().actualizarCobro("x".repeat(101), null, T2))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
