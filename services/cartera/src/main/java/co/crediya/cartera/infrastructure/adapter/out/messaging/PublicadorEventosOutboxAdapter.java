package co.crediya.cartera.infrastructure.adapter.out.messaging;

import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.CreditoDesembolsado;
import co.crediya.cartera.domain.EventoCredito;
import co.crediya.cartera.domain.PagoAplicado;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador de salida: implementa {@link PublicadorEventosPort} escribiendo los eventos en la
 * bandeja {@code outbox_eventos}. NO habla con RabbitMQ: de eso se ocupa {@link OutboxRelay}.
 *
 * <p>{@code Propagation.MANDATORY} obliga a que ya exista una transacción abierta (la del caso de uso):
 * si alguien llamara a este método sin transacción, fallaría en lugar de guardar el evento por separado y
 * romper la garantía de atomicidad.
 *
 * <p>Contratos de formato (iguales para todos los servicios): los montos son números JSON con 2
 * decimales, las tasas son porcentajes (24.50 = 24,50 % E.A.) y las fechas son instantes ISO-8601 en UTC.
 */
@Component
class PublicadorEventosOutboxAdapter implements PublicadorEventosPort {

    static final String TIPO_DESEMBOLSADO = "credito.desembolsado";
    static final String TIPO_PAGO_APLICADO = "pago.aplicado";

    private final OutboxEventoJpaRepository repositorio;
    private final JsonMapper json;

    PublicadorEventosOutboxAdapter(OutboxEventoJpaRepository repositorio, JsonMapper json) {
        this.repositorio = repositorio;
        this.json = json;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publicar(List<EventoCredito> eventos) {
        for (EventoCredito evento : eventos) {
            OutboxEventoEntity fila = new OutboxEventoEntity();
            fila.id = UUID.randomUUID();
            fila.ocurridoEn = evento.ocurridoEn();
            // Se publica de inmediato: el primer intento no espera (una fecha antigua siempre ya "toca").
            fila.proximoIntento = Instant.EPOCH;
            // El "switch" sobre una interfaz sellada es exhaustivo: si se agrega un evento nuevo y
            // no se maneja aquí, el código no compila.
            switch (evento) {
                case CreditoDesembolsado desembolsado -> {
                    fila.tipo = TIPO_DESEMBOLSADO;
                    fila.datos = json.writeValueAsString(datosDe(desembolsado));
                }
                case PagoAplicado pago -> {
                    fila.tipo = TIPO_PAGO_APLICADO;
                    fila.datos = json.writeValueAsString(datosDe(pago));
                }
            }
            repositorio.save(fila);
        }
    }

    private static Map<String, Object> datosDe(CreditoDesembolsado e) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("creditoId", e.creditoId().toString());
        datos.put("solicitudId", e.solicitudId().toString());
        datos.put("clienteId", e.clienteId().valor());
        datos.put("monto", e.monto().valor());
        return datos;
    }

    private static Map<String, Object> datosDe(PagoAplicado e) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("creditoId", e.creditoId().toString());
        datos.put("clienteId", e.clienteId().valor());
        datos.put("numeroCuota", e.numeroCuota());
        datos.put("valor", e.valor().valor());
        datos.put("saldoPendiente", e.saldoPendiente().valor());
        return datos;
    }
}
