package co.crediya.cartera.domain;

/** Una regla de negocio no se cumple (por ejemplo, pagar una cuota fuera de orden). HTTP 422. */
public class ReglaDeNegocioException extends CrediYaException {

    public ReglaDeNegocioException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }
}
