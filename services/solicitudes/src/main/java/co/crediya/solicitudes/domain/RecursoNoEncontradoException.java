package co.crediya.solicitudes.domain;

/** El recurso pedido no existe (o no es visible para quien lo pide). HTTP 404. */
public class RecursoNoEncontradoException extends CrediYaException {

    public RecursoNoEncontradoException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }

    public static RecursoNoEncontradoException solicitud(SolicitudId id) {
        return new RecursoNoEncontradoException(
                CodigoError.SOLICITUD_NO_ENCONTRADA, "No existe la solicitud " + id);
    }
}
