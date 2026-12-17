package co.crediya.solicitudes.domain;

/** La operación no es posible en el estado actual del recurso (por ejemplo, aprobar una solicitud ya rechazada). HTTP 409. */
public class ConflictoDeEstadoException extends CrediYaException {

    public ConflictoDeEstadoException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }
}
