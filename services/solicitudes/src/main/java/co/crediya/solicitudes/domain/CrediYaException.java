package co.crediya.solicitudes.domain;

/**
 * Raíz de las excepciones de negocio. Lleva el {@link CodigoError} que verá el cliente de la API.
 *
 * <p>Es una excepción no verificada (RuntimeException): en Java moderno las verificadas
 * ("checked") obligan a declarar {@code throws} en cada capa y casi nadie las usa en lógica de
 * negocio. Es el equivalente a una clase de error propia que extiende {@code Error} en TypeScript.
 *
 * <p>Se subdivide en tres tipos según el estado HTTP que les corresponde:
 * {@link ReglaDeNegocioException} (422), {@link ConflictoDeEstadoException} (409) y
 * {@link RecursoNoEncontradoException} (404).
 */
public abstract class CrediYaException extends RuntimeException {

    private final CodigoError codigo;

    protected CrediYaException(CodigoError codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public CodigoError codigo() {
        return codigo;
    }
}
