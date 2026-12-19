package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de {@code POST /api/auth/login}.
 *
 * <p>Los límites de tamaño se validan antes de llegar a BCrypt: BCrypt solo admite claves de hasta 72 <b>bytes</b>
 * (una clave más larga es un error, o en versiones antiguas se truncaba en silencio), y aceptar textos enormes
 * permitiría gastar CPU y memoria con una sola petición. Una entrada demasiado larga responde 400 DATOS_INVALIDOS.
 *
 * <p><b>Caracteres y bytes no son lo mismo.</b> {@code @Size} cuenta caracteres, no bytes: en UTF-8 una letra como
 * la "ñ" ocupa 2 bytes. Una clave de 72 "ñ" pasa la validación (72 caracteres) pero mide 144 bytes. Esa clave nunca
 * puede ser correcta, así que no se rechaza con 400: llega al codificador, cuyo {@code matches} devuelve
 * {@code false} y el login responde 401 CREDENCIALES_INVALIDAS, igual que con cualquier clave incorrecta (con un
 * usuario inexistente se compara contra un hash de relleno y el resultado es el mismo).
 *
 * @param usuario nombre de usuario, hasta 50 caracteres
 * @param clave   clave en texto plano, hasta 72 caracteres; el límite real de BCrypt es de 72 bytes
 */
public record LoginRequest(@NotBlank @Size(max = 50) String usuario, @NotBlank @Size(max = 72) String clave) {
}
