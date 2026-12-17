package co.crediya.notificaciones.infrastructure.adapter.in.web;

import co.crediya.notificaciones.domain.Notificacion;
import java.time.Instant;
import java.util.UUID;

/**
 * Una notificación tal como la ve el frontend: {@code {id, tipo, mensaje, ocurridoEn}}.
 *
 * <p>Es el contrato público de la API (como un DTO de respuesta en NestJS): no expone el objeto del dominio, para poder
 * cambiar el dominio sin romper al frontend. {@code tipo} es el nombre del enum ({@code SOLICITUD_APROBADA},
 * {@code SOLICITUD_RECHAZADA}, {@code CREDITO_DESEMBOLSADO} o {@code PAGO_APLICADO}) y {@code ocurridoEn} es el instante
 * del hecho en ISO-8601 UTC, no el de su procesamiento. No incluye el {@code clienteId} (es el del propio token) ni el
 * {@code eventoId} (un detalle interno de idempotencia).
 */
public record NotificacionResponse(UUID id, String tipo, String mensaje, Instant ocurridoEn) {

    public static NotificacionResponse de(Notificacion n) {
        return new NotificacionResponse(n.id(), n.tipo().name(), n.mensaje(), n.ocurridoEn());
    }
}
