package co.crediya.cartera.infrastructure.adapter.in.scheduling;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase.Resumen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Adaptador de entrada programado: cada cierto tiempo pide confirmar los pagos en línea pendientes a los que el cliente
 * no volvió (por ejemplo, porque cerró la pestaña antes de que la pasarela lo redirigiera).
 *
 * <p>Solo existe con {@code PAGOS_PASARELA=openpay} y con {@code crediya.pagos.reconciliacion.habilitada} en
 * {@code true} (el valor por defecto); las pruebas de integración lo apagan para que sean deterministas. Con el modo
 * simulado no hay pasarela que consultar.
 *
 * <p>{@code fixedDelay} espera a que termine una pasada antes de contar el intervalo, así que dos pasadas de la misma
 * instancia nunca se solapan. Si hubiera varias instancias de cartera, sus pasadas sí podrían coincidir, y es seguro: cada
 * confirmación bloquea la fila del intento y comprueba de nuevo su estado, de modo que el pago se aplica una sola vez.
 * El scheduling se activa con {@code @EnableScheduling} en {@code RabbitConfig}.
 *
 * <p>Registro: una línea INFO por pasada solo cuando algo cambió; una pasada tranquila (sin intentos, o sin cambios) se
 * anota en DEBUG, para que correr cada minuto no llene el registro. Los fallos de cada intento ya los avisa el caso de
 * uso, sin datos sensibles.
 */
@Component
@ConditionalOnExpression("'${crediya.pagos.pasarela:simulada}'.equalsIgnoreCase('openpay') "
        + "and ${crediya.pagos.reconciliacion.habilitada:true}")
class ReconciliadorDePagos {

    private static final Logger LOG = LoggerFactory.getLogger(ReconciliadorDePagos.class);

    private final ReconciliarPagosEnLineaUseCase reconciliar;

    ReconciliadorDePagos(ReconciliarPagosEnLineaUseCase reconciliar) {
        this.reconciliar = reconciliar;
    }

    @Scheduled(fixedDelayString = "${crediya.pagos.reconciliacion.intervalo:60s}")
    void reconciliarPendientes() {
        try {
            Resumen resumen = reconciliar.reconciliar();
            if (resumen.cambiados() > 0) {
                LOG.info("Reconciliación de pagos en línea: {} intento(s) revisado(s), {} cambiado(s), {} con error.",
                        resumen.revisados(), resumen.cambiados(), resumen.fallidos());
            } else {
                LOG.debug("Reconciliación de pagos en línea sin cambios: {} intento(s) revisado(s), {} con error.",
                        resumen.revisados(), resumen.fallidos());
            }
        } catch (RuntimeException e) {
            // Por ejemplo, la base de datos no responde: no es grave, la próxima pasada reintenta.
            LOG.warn("No se pudo ejecutar la reconciliación de pagos en línea: {}", e.getClass().getSimpleName());
        }
    }
}
