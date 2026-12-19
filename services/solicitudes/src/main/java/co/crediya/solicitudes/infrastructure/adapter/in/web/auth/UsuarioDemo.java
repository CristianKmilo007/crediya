package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

/**
 * Usuario de demostración. {@code claveHash} es el hash BCrypt de la clave; la clave en texto plano
 * no existe en el código (solo en la documentación de la demo).
 */
record UsuarioDemo(String usuario, String claveHash, String nombre, String rol, String clienteId) {
}
