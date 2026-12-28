package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import java.util.Map;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Directorio en memoria de los seis usuarios de la demostración.
 *
 * <p>El login es un subdominio "genérico": no es el negocio del banco, así que vive solo en
 * infraestructura, sin dominio ni casos de uso. En producción se reemplaza por un proveedor de
 * identidad (Keycloak o Microsoft Entra ID) y este directorio, el controlador de login y el emisor de
 * tokens desaparecen: el servicio solo valida los tokens que otro emite.
 *
 * <p>Las claves se guardan como hashes BCrypt precalculados (BCrypt incluye una sal aleatoria y es
 * deliberadamente lento, para que un hash filtrado sea costoso de romper). Credenciales de la demo:
 *
 * <ul>
 *   <li>de uso general, documentadas en el README: cliente1 / cliente123, cliente2 / cliente123 y
 *       analista1 / analista123;
 *   <li>de empresas invitadas: iassoftware / iassoftware123, keppri / keppri123 y
 *       tataconsultancy / tataconsultancy123.
 * </ul>
 */
@Component
class DirectorioUsuariosDemo {

    private static final String HASH_CLIENTE =
            "$2a$10$S.FjOYR6730VSQ6J2zf9Zuk/rqHAiP/xiUwVLoi9W4yYo.cdS7MWK";
    private static final String HASH_IAS_SOFTWARE =
            "$2a$10$1fZVTO7VmJBG2Fb4pj7VFOSwBsRv5psCwFupkylUCJEOdcwoi6bM2";
    private static final String HASH_KEPPRI =
            "$2a$10$gFd3eT3qlpVmgTnIXEe6LeEravrIE1J7sjiZQuCcmNFKZ36ADA79e";
    private static final String HASH_TATA_CONSULTANCY =
            "$2a$10$JwWzC7Fuk79PA2cFbHUU0.Zfg.AZx18xwNsgGm3v8CwTBk3Jpx5Zu";
    private static final String HASH_ANALISTA =
            "$2a$10$s8XslSXPhYkzs3XHL1/BA.HPHdjPkaIx/A5APXm/fvoSLMHJXoEqW";

    private final Map<String, UsuarioDemo> usuarios = Map.of(
            "cliente1", new UsuarioDemo("cliente1", HASH_CLIENTE, "Ana Gómez", "CLIENTE", "CLI-001"),
            "cliente2", new UsuarioDemo("cliente2", HASH_CLIENTE, "Luis Pérez", "CLIENTE", "CLI-002"),
            "iassoftware",
            new UsuarioDemo("iassoftware", HASH_IAS_SOFTWARE, "IAS Software", "CLIENTE", "CLI-003"),
            "keppri", new UsuarioDemo("keppri", HASH_KEPPRI, "Keppri", "CLIENTE", "CLI-004"),
            "tataconsultancy",
            new UsuarioDemo(
                    "tataconsultancy", HASH_TATA_CONSULTANCY, "Tata Consultancy", "CLIENTE", "CLI-005"),
            "analista1", new UsuarioDemo("analista1", HASH_ANALISTA, "Marta Ríos", "ANALISTA", null));

    private final PasswordEncoder codificador;

    DirectorioUsuariosDemo(PasswordEncoder codificador) {
        this.codificador = codificador;
    }

    /**
     * Devuelve el usuario si el nombre existe y la clave coincide. Cuando el usuario no existe se compara
     * igual contra un hash, para que la respuesta tarde lo mismo y no revele qué usuarios existen.
     */
    Optional<UsuarioDemo> autenticar(String usuario, String clave) {
        UsuarioDemo encontrado = usuarios.get(usuario);
        String hash = encontrado != null ? encontrado.claveHash() : HASH_CLIENTE;
        boolean coincide = codificador.matches(clave, hash);
        return coincide && encontrado != null ? Optional.of(encontrado) : Optional.empty();
    }
}
