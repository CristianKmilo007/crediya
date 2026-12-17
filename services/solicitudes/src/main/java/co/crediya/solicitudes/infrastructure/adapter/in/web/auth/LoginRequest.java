package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de {@code POST /api/auth/login}.
 *
 * <p>Los límites de tamaño se validan antes de llegar a BCrypt: BCrypt solo lee los primeros 72 bytes de la clave,
 * así que una clave más larga es un error (o, en versiones antiguas, se truncaba en silencio), y aceptar textos
 * enormes permitiría gastar CPU y memoria con una sola petición. Una entrada demasiado larga responde
 * 400 DATOS_INVALIDOS.
 *
 * @param usuario nombre de usuario, hasta 50 caracteres
 * @param clave   clave en texto plano, hasta 72 caracteres (el límite de entrada de BCrypt)
 */
public record LoginRequest(@NotBlank @Size(max = 50) String usuario, @NotBlank @Size(max = 72) String clave) {
}
