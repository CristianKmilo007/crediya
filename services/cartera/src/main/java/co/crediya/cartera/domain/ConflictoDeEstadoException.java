package co.crediya.cartera.domain;

/** La operación no es posible en el estado actual del recurso (por ejemplo, pagar una cuota ya pagada). HTTP 409. */
public class ConflictoDeEstadoException extends CrediYaException {

    public ConflictoDeEstadoException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }
}
