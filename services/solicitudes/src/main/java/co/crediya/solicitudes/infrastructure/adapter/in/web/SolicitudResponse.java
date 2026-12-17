package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.domain.Solicitud;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Representación JSON de una solicitud. Montos con 2 decimales, tasa como porcentaje (24.50 = 24,50 % E.A.)
 * y fechas como instantes ISO-8601 en UTC. {@code motivoRechazo} y {@code resueltaEn} son nulos mientras no aplican.
 */
public record SolicitudResponse(
        String id,
        String clienteId,
        BigDecimal monto,
        int plazoMeses,
        BigDecimal ingresosMensuales,
        BigDecimal tasaEfectivaAnual,
        BigDecimal cuotaMensual,
        String estado,
        String motivoRechazo,
        Instant creadaEn,
        Instant resueltaEn) {

    static SolicitudResponse de(Solicitud s) {
        return new SolicitudResponse(
                s.id().toString(),
                s.clienteId().valor(),
                s.monto().valor(),
                s.plazo().meses(),
                s.ingresosMensuales().valor(),
                s.tasa().efectivaAnualPorcentaje(),
                s.cuotaMensual().valor(),
                s.estado().name(),
                s.motivoRechazo(),
                s.creadaEn(),
                s.resueltaEn());
    }
}
