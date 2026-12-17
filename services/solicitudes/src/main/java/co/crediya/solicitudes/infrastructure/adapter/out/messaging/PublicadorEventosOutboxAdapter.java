package co.crediya.solicitudes.infrastructure.adapter.out.messaging;

import co.crediya.solicitudes.application.port.out.PublicadorEventosPort;
import co.crediya.solicitudes.domain.EventoSolicitud;
import co.crediya.solicitudes.domain.SolicitudAprobada;
import co.crediya.solicitudes.domain.SolicitudRechazada;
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

    static final String TIPO_APROBADA = "solicitud.aprobada";
    static final String TIPO_RECHAZADA = "solicitud.rechazada";

    private final OutboxEventoJpaRepository repositorio;
    private final JsonMapper json;

    PublicadorEventosOutboxAdapter(OutboxEventoJpaRepository repositorio, JsonMapper json) {
        this.repositorio = repositorio;
        this.json = json;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publicar(List<EventoSolicitud> eventos) {
        for (EventoSolicitud evento : eventos) {
            OutboxEventoEntity fila = new OutboxEventoEntity();
            fila.id = UUID.randomUUID();
            fila.ocurridoEn = evento.ocurridoEn();
            // Disponible para el relay desde ya: un evento nuevo no espera (EPOCH evita depender de relojes distintos).
            fila.proximoIntento = Instant.EPOCH;
            // El "switch" sobre una interfaz sellada es exhaustivo: si se agrega un evento nuevo y
            // no se maneja aquí, el código no compila.
            switch (evento) {
                case SolicitudAprobada aprobada -> {
                    fila.tipo = TIPO_APROBADA;
                    fila.datos = json.writeValueAsString(datosDe(aprobada));
                }
                case SolicitudRechazada rechazada -> {
                    fila.tipo = TIPO_RECHAZADA;
                    fila.datos = json.writeValueAsString(datosDe(rechazada));
                }
            }
            repositorio.save(fila);
        }
    }

    private static Map<String, Object> datosDe(SolicitudAprobada e) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("solicitudId", e.solicitudId().toString());
        datos.put("clienteId", e.clienteId().valor());
        datos.put("monto", e.monto().valor());
        datos.put("plazoMeses", e.plazo().meses());
        datos.put("tasaEfectivaAnual", e.tasa().efectivaAnualPorcentaje());
        datos.put("cuotaMensual", e.cuotaMensual().valor());
        return datos;
    }

    private static Map<String, Object> datosDe(SolicitudRechazada e) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("solicitudId", e.solicitudId().toString());
        datos.put("clienteId", e.clienteId().valor());
        datos.put("motivo", e.motivo());
        return datos;
    }
}
