package co.crediya.solicitudes.infrastructure.adapter.in.web;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/**
 * Cuerpo de {@code POST /api/solicitudes}. Bean Validation revisa solo el formato (campo presente, número
 * positivo, máximo 2 decimales); las reglas de negocio (rangos, capacidad de pago) las aplica el dominio.
 * Es el equivalente a un DTO con {@code class-validator} en NestJS.
 */
public record SolicitudRequest(
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal monto,
        @NotNull @Positive Integer plazoMeses,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal ingresosMensuales) {
}
