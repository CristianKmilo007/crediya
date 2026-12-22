package co.crediya.cartera.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.crediya.cartera.IntegracionBase;
import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integración del adaptador de intentos de pago con PostgreSQL real: ida y vuelta de todos los campos, unicidad del
 * intento pendiente por cuota, consulta de pendientes con cobro y bloqueo de la fila.
 *
 * <p>Cada prueba crea su propio crédito (por el camino real del evento de aprobación) con un cliente único. Las pruebas
 * de ventana de tiempo usan fechas lejanas y propias de cada prueba, para no mezclarse con filas de otras pruebas del
 * contexto compartido.
 *
 * <p>No se incluye una prueba de que un segundo bloqueador espere al primero: exigiría hilos, esperas y tiempos límite,
 * y sería lenta y propensa a fallos intermitentes. El bloqueo se verifica solo en lo esencial: la consulta funciona
 * dentro de una transacción y la fila se puede actualizar a continuación.
 */
class IntentoPagoRepositoryAdapterIT extends IntegracionBase {

    private static final Instant T0 = Instant.parse("2026-12-21T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-21T10:05:00Z");

    @Autowired
    IntentoPagoRepositoryPort repositorio;
    @Autowired
    TransactionTemplate transacciones;

    private CreditoId nuevoCredito() {
        return new CreditoId(crearCredito(clienteUnico("CLI")));
    }

    private static IntentoPago intento(CreditoId credito, int cuota, Instant creadoEn) {
        return IntentoPago.iniciar(IntentoPagoId.nuevo(), credito, new ClienteId("CLI-001"), cuota,
                new Dinero(new BigDecimal("936496.68")), "openpay", creadoEn);
    }

    /** Intento PENDIENTE con cobro registrado, ya guardado, creado en {@code creadoEn}. */
    private IntentoPago conCobroGuardado(CreditoId credito, int cuota, Instant creadoEn) {
        IntentoPago intento = intento(credito, cuota, creadoEn);
        intento.registrarCobro("tr-" + UUID.randomUUID(), "https://pasarela.test/" + UUID.randomUUID(), creadoEn);
        repositorio.guardar(intento);
        return intento;
    }

    private static void assertPagoEnCurso(Throwable error) {
        assertThat(error).isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.PAGO_EN_CURSO);
    }

    @Test
    @DisplayName("guardar y buscarPorId devuelven todos los campos, y guardar de nuevo actualiza la misma fila")
    void idaYVuelta() {
        CreditoId credito = nuevoCredito();
        IntentoPago intento = intento(credito, 2, T0);
        intento.registrarCobro("tr-abc", "https://pasarela.test/pagar/tr-abc", T1);
        repositorio.guardar(intento);

        IntentoPago leido = repositorio.buscarPorId(intento.id()).orElseThrow();

        assertThat(leido.id()).isEqualTo(intento.id());
        assertThat(leido.creditoId()).isEqualTo(credito);
        assertThat(leido.clienteId()).isEqualTo(new ClienteId("CLI-001"));
        assertThat(leido.numeroCuota()).isEqualTo(2);
        assertThat(leido.valor()).isEqualTo(new Dinero(new BigDecimal("936496.68")));
        assertThat(leido.pasarela()).isEqualTo("openpay");
        assertThat(leido.estado()).isEqualTo(EstadoIntentoPago.PENDIENTE);
        assertThat(leido.transaccionId()).isEqualTo("tr-abc");
        assertThat(leido.urlPago()).isEqualTo("https://pasarela.test/pagar/tr-abc");
        assertThat(leido.motivo()).isNull();
        assertThat(leido.creadoEn()).isEqualTo(T0);
        assertThat(leido.actualizadoEn()).isEqualTo(T1);

        leido.rechazar("tarjeta declinada", T1.plusSeconds(60));
        repositorio.guardar(leido);

        IntentoPago actualizado = repositorio.buscarPorId(intento.id()).orElseThrow();
        assertThat(actualizado.estado()).isEqualTo(EstadoIntentoPago.RECHAZADO);
        assertThat(actualizado.motivo()).isEqualTo("tarjeta declinada");
        assertThat(actualizado.actualizadoEn()).isEqualTo(T1.plusSeconds(60));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE id = ?", Integer.class,
                intento.id().valor())).isEqualTo(1);
    }

    @Test
    @DisplayName("buscarPorId devuelve vacío si el intento no existe")
    void noExiste() {
        assertThat(repositorio.buscarPorId(IntentoPagoId.nuevo())).isEmpty();
        Optional<IntentoPago> bloqueado = transacciones.execute(
                estado -> repositorio.buscarPorIdParaActualizar(IntentoPagoId.nuevo()));
        assertThat(bloqueado).isEmpty();
    }

    @Test
    @DisplayName("buscarPorIdParaActualizar exige una transacción: sin ella falla en lugar de bloquear en falso")
    void bloqueoSinTransaccionFalla() {
        assertThatThrownBy(() -> repositorio.buscarPorIdParaActualizar(IntentoPagoId.nuevo()))
                .isInstanceOf(org.springframework.dao.InvalidDataAccessApiUsageException.class);
    }

    @Test
    @DisplayName("buscarPendiente encuentra solo el intento PENDIENTE de esa cuota")
    void buscaPendiente() {
        CreditoId credito = nuevoCredito();
        IntentoPago pendiente = intento(credito, 1, T0);
        repositorio.guardar(pendiente);
        IntentoPago otraCuota = intento(credito, 2, T0);
        otraCuota.rechazar("x", T1);
        repositorio.guardar(otraCuota);

        Optional<IntentoPago> encontrado = repositorio.buscarPendiente(credito, 1);

        assertThat(encontrado).isPresent();
        assertThat(encontrado.get().id()).isEqualTo(pendiente.id());
        assertThat(repositorio.buscarPendiente(credito, 2)).isEmpty();
        assertThat(repositorio.buscarPendiente(credito, 3)).isEmpty();
        assertThat(repositorio.buscarPendiente(nuevoCredito(), 1)).isEmpty();
    }

    @Test
    @DisplayName("un segundo intento PENDIENTE para la misma cuota falla con 409 PAGO_EN_CURSO")
    void segundoPendienteFalla() {
        CreditoId credito = nuevoCredito();
        repositorio.guardar(intento(credito, 1, T0));

        assertThatThrownBy(() -> repositorio.guardar(intento(credito, 1, T1)))
                .satisfies(IntentoPagoRepositoryAdapterIT::assertPagoEnCurso);

        // Otra cuota del mismo crédito sí admite su propio intento pendiente.
        repositorio.guardar(intento(credito, 2, T1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id = ?", Integer.class,
                credito.valor())).isEqualTo(2);
    }

    @Test
    @DisplayName("se permite un nuevo intento PENDIENTE cuando el anterior quedó RECHAZADO, FALLIDO o APROBADO")
    void nuevoTrasTerminar() {
        CreditoId credito = nuevoCredito();
        for (int cuota = 1; cuota <= 3; cuota++) {
            IntentoPago anterior = intento(credito, cuota, T0);
            repositorio.guardar(anterior);
            switch (cuota) {
                case 1 -> anterior.rechazar("x", T1);
                case 2 -> anterior.marcarFallido("x", T1);
                default -> anterior.aprobar(T1);
            }
            repositorio.guardar(anterior);

            int numeroCuota = cuota;
            IntentoPago siguiente = intento(credito, numeroCuota, T1);
            repositorio.guardar(siguiente);

            assertThat(repositorio.buscarPendiente(credito, numeroCuota)).get().extracting(IntentoPago::id)
                    .isEqualTo(siguiente.id());
        }
    }

    @Test
    @DisplayName("otra violación de integridad (cobro de la pasarela repetido) no se traduce a PAGO_EN_CURSO")
    void otraViolacionSePropaga() {
        CreditoId credito = nuevoCredito();
        IntentoPago primero = intento(credito, 1, T0);
        primero.registrarCobro("tr-repetido-" + credito, "https://pasarela.test/a", T0);
        repositorio.guardar(primero);
        IntentoPago segundo = intento(credito, 2, T0);
        segundo.registrarCobro("tr-repetido-" + credito, "https://pasarela.test/b", T0);

        assertThatThrownBy(() -> repositorio.guardar(segundo)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("buscarPendientesConCobro filtra por estado, cobro y ventana [desde, hasta), y ordena y limita")
    void pendientesConCobro() {
        CreditoId credito = nuevoCredito();
        Instant base = Instant.parse("2040-03-01T00:00:00Z");
        // Dentro de la ventana, con cobro, pendientes: se insertan fuera de orden para comprobar el orden.
        IntentoPago tercero = conCobroGuardado(credito, 3, base.plusSeconds(30));
        IntentoPago primero = conCobroGuardado(credito, 1, base);
        IntentoPago segundo = conCobroGuardado(credito, 2, base.plusSeconds(10));
        // Ruido que no debe aparecer:
        repositorio.guardar(intento(credito, 4, base.plusSeconds(5)));  // PENDIENTE sin cobro
        IntentoPago rechazado = conCobroGuardado(credito, 5, base.plusSeconds(6));
        rechazado.rechazar("x", base.plusSeconds(7));
        repositorio.guardar(rechazado);
        IntentoPago aprobado = conCobroGuardado(credito, 6, base.plusSeconds(8));
        aprobado.aprobar(base.plusSeconds(9));
        repositorio.guardar(aprobado);
        conCobroGuardado(credito, 7, base.minusSeconds(1));             // antes de la ventana
        conCobroGuardado(credito, 8, base.plusSeconds(60));             // justo en "hasta": el límite superior excluye

        Instant desde = base;
        Instant hasta = base.plusSeconds(60);

        List<IntentoPago> todos = repositorio.buscarPendientesConCobro(desde, hasta, 50);
        assertThat(todos).extracting(IntentoPago::id).containsExactly(primero.id(), segundo.id(), tercero.id());

        List<IntentoPago> limitados = repositorio.buscarPendientesConCobro(desde, hasta, 2);
        assertThat(limitados).extracting(IntentoPago::id).containsExactly(primero.id(), segundo.id());

        // El límite inferior es inclusivo.
        assertThat(repositorio.buscarPendientesConCobro(base, base.plusSeconds(1), 50)).extracting(IntentoPago::id)
                .containsExactly(primero.id());
    }

    @Test
    @DisplayName("buscarPorIdParaActualizar funciona dentro de una transacción y permite actualizar la fila")
    void bloqueaDentroDeTransaccion() {
        CreditoId credito = nuevoCredito();
        IntentoPago intento = conCobroGuardado(credito, 1, T0);

        Boolean aprobado = transacciones.execute(estado -> {
            IntentoPago bloqueado = repositorio.buscarPorIdParaActualizar(intento.id()).orElseThrow();
            boolean cambio = bloqueado.aprobar(T1);
            repositorio.guardar(bloqueado);
            return cambio;
        });

        assertThat(aprobado).isTrue();
        assertThat(repositorio.buscarPorId(intento.id()).orElseThrow().estado()).isEqualTo(EstadoIntentoPago.APROBADO);
    }
}
