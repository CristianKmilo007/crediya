package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.domain.Simulacion;
import java.math.BigDecimal;

/**
 * Respuesta de la simulación. Montos con 2 decimales, {@code tasaEfectivaAnual} como porcentaje con
 * 2 decimales (24.50) y {@code tasaMensual} como porcentaje con 4 decimales (1.8429).
 */
public record SimulacionResponse(
        BigDecimal monto,
        int plazoMeses,
        BigDecimal tasaEfectivaAnual,
        BigDecimal tasaMensual,
        BigDecimal cuotaMensual,
        BigDecimal totalAPagar) {

    static SimulacionResponse de(Simulacion s) {
        return new SimulacionResponse(
                s.monto().valor(),
                s.plazo().meses(),
                s.tasa().efectivaAnualPorcentaje(),
                s.tasa().mensualPorcentaje(),
                s.cuotaMensual().valor(),
                s.totalAPagar().valor());
    }
}
