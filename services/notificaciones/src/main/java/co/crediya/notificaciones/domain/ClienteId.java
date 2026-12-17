package co.crediya.notificaciones.domain;

/**
 * Identificador de un cliente del banco, por ejemplo {@code CLI-001}.
 *
 * <p>Se modela como tipo propio (y no como un simple String) para que el compilador impida mezclarlo con otros
 * textos. En TypeScript sería un "branded type".
 *
 * <p>El largo máximo (20 caracteres) es el de la columna {@code cliente_id} de la base de datos y el que valida el
 * token JWT: un evento con un identificador más largo es un dato inválido y se rechaza aquí, en lugar de fallar al
 * guardar con un error de base de datos.
 */
public record ClienteId(String valor) {

    /** Largo máximo del identificador del cliente. */
    public static final int LARGO_MAXIMO = 20;

    public ClienteId {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("El identificador del cliente es obligatorio");
        }
        if (valor.length() > LARGO_MAXIMO) {
            throw new IllegalArgumentException(
                    "El identificador del cliente no puede superar " + LARGO_MAXIMO + " caracteres");
        }
    }
}
