package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import co.crediya.solicitudes.infrastructure.adapter.in.web.ErrorRespuesta;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inicio de sesión de la demostración: {@code POST /api/auth/login}. Es público (no exige token).
 * Valida usuario y clave contra el directorio de demostración y devuelve un JWT.
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final DirectorioUsuariosDemo directorio;
    private final EmisorTokens emisor;

    AuthController(DirectorioUsuariosDemo directorio, EmisorTokens emisor) {
        this.directorio = directorio;
        this.emisor = emisor;
    }

    /**
     * Autentica al usuario y devuelve su token. Un usuario inexistente y una clave incorrecta responden lo mismo
     * (401 CREDENCIALES_INVALIDAS) para no revelar qué usuarios existen; un cuerpo inválido o demasiado largo
     * responde 400 antes de llegar aquí (por {@code @Valid}).
     */
    @PostMapping("/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        return directorio.autenticar(request.usuario(), request.clave())
                .<ResponseEntity<?>>map(u -> ResponseEntity.ok(new LoginResponse(
                        emisor.emitir(u), u.usuario(), u.nombre(), u.rol(), u.clienteId())))
                // El mismo mensaje para "usuario inexistente" y "clave incorrecta".
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ErrorRespuesta.de("CREDENCIALES_INVALIDAS", "Usuario o clave incorrectos")));
    }
}
