package co.crediya.solicitudes.domain;

/**
 * Identificador de un cliente del banco, por ejemplo {@code CLI-001}.
 *
 * <p>Se modela como tipo propio (y no como un simple String) para que el compilador impida
 * mezclarlo con otros textos, como el identificador de una solicitud. En TypeScript sería un
 * "branded type".
 */
public record ClienteId(String valor) {

    public ClienteId {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("El identificador del cliente es obligatorio");
        }
    }
}
