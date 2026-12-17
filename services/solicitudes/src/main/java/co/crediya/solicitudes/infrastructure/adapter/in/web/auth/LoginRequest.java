package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import jakarta.validation.constraints.NotBlank;

/** Cuerpo de {@code POST /api/auth/login}. */
public record LoginRequest(@NotBlank String usuario, @NotBlank String clave) {
}
