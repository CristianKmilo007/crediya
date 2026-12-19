package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

/**
 * Respuesta del login: el token JWT y los datos que el frontend muestra. {@code clienteId} es nulo
 * para los analistas (no son clientes).
 */
public record LoginResponse(String token, String usuario, String nombre, String rol, String clienteId) {
}
