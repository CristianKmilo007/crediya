package co.crediya.solicitudes.domain;

/** Una regla de negocio no se cumple (monto fuera de rango, capacidad de pago insuficiente...). HTTP 422. */
public class ReglaDeNegocioException extends CrediYaException {

    public ReglaDeNegocioException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }
}
