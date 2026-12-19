package co.crediya.solicitudes.infrastructure.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Cuerpo de {@code POST /api/solicitudes/{id}/rechazo}: el motivo es obligatorio (máximo 500 caracteres). */
public record RechazoRequest(@NotBlank @Size(max = 500) String motivo) {
}
