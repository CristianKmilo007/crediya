package co.crediya.cartera.infrastructure.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.crediya.cartera.IntegracionBase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La bandeja de salida y el agregado deben confirmarse o deshacerse JUNTOS: si la transacción falla después de dejar
 * el evento en la bandeja, no puede quedar ni el crédito ni el evento (un evento sin crédito sería una mentira
 * publicada). Se prueba con PostgreSQL real y las dos propiedades del adaptador:
 * <ul>
 *   <li>{@code Propagation.MANDATORY}: fuera de una transacción se niega a escribir;</li>
 *   <li>dentro de la transacción del caso de uso, una excepción deshace la fila de la bandeja y el crédito.</li>
 * </ul>
 * Está en el paquete del adaptador (de visibilidad de paquete) y es el equivalente, en cartera, de la prueba de
 * solicitudes {@code PersistenciaYOutboxIT}.
 */
class OutboxTransaccionalIT extends IntegracionBase {

    @Autowired
    PublicadorEventosPort publicador;
    @Autowired
    CreditoRepositoryPort repositorio;
    @Autowired
    TransactionTemplate transaccion;

    private static Credito nuevoCredito() {
        return Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), new ClienteId("OUT-1"),
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"), new Dinero(new BigDecimal("936496.68")),
                Instant.now());
    }

    private int filasDeBandeja(CreditoId id) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_eventos WHERE datos LIKE ?", Integer.class,
                "%" + id + "%");
    }

    private int creditos(CreditoId id) {
        return jdbc.queryForObject("SELECT count(*) FROM creditos WHERE id = ?", Integer.class, id.valor());
    }

    @Test
    @DisplayName("sin transacción abierta, el adaptador de la bandeja se niega a escribir (Propagation.MANDATORY)")
    void seNiegaAEscribirFueraDeUnaTransaccion() {
        Credito credito = nuevoCredito();

        assertThatThrownBy(() -> publicador.publicar(credito.extraerEventos()))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(filasDeBandeja(credito.id())).isZero();
    }

    @Test
    @DisplayName("si la transacción falla tras publicar a la bandeja, se deshacen juntos el crédito y su evento")
    void elCreditoYElEventoSeDeshacenJuntos() {
        Credito credito = nuevoCredito();

        assertThatThrownBy(() -> transaccion.executeWithoutResult(estado -> {
            repositorio.guardar(credito);
            publicador.publicar(credito.extraerEventos());
            // Dentro de la transacción ambos existen...
            assertThat(creditoVisibleEnLaTransaccion(credito.id())).isTrue();
            throw new IllegalStateException("fallo simulado antes de confirmar");
        })).isInstanceOf(IllegalStateException.class);

        // ...y al fallar, no queda ninguno.
        assertThat(creditos(credito.id())).isZero();
        assertThat(filasDeBandeja(credito.id())).isZero();
    }

    @Test
    @DisplayName("control: si la transacción se confirma, quedan el crédito y su evento en la bandeja")
    void siSeConfirmaQuedanAmbos() {
        colaEnlazada("it.outbox", "credito.desembolsado");
        Credito credito = nuevoCredito();

        transaccion.executeWithoutResult(estado -> {
            repositorio.guardar(credito);
            publicador.publicar(credito.extraerEventos());
        });

        assertThat(creditos(credito.id())).isEqualTo(1);
        assertThat(filasDeBandeja(credito.id())).isEqualTo(1);
    }

    /** Lee desde la misma transacción (otra conexión aún no vería el crédito sin confirmar). */
    private boolean creditoVisibleEnLaTransaccion(CreditoId id) {
        return repositorio.buscarPorId(id).isPresent();
    }
}
