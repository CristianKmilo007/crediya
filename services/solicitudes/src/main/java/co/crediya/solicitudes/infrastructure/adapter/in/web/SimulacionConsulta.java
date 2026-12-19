package co.crediya.solicitudes.infrastructure.adapter.in.web;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/**
 * Parámetros de consulta de {@code GET /api/simulaciones?monto=&plazo=}. Aquí solo se valida el
 * formato (obligatorio, numérico, positivo, máximo 2 decimales); si el monto o el plazo están fuera
 * del rango del negocio, lo decide el dominio y responde 422.
 */
public record SimulacionConsulta(
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal monto,
        @NotNull @Positive Integer plazo) {
}
