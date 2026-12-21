package co.crediya.cartera.domain;

/** El recurso pedido no existe (o no es visible para quien lo pide). HTTP 404. */
public class RecursoNoEncontradoException extends CrediYaException {

    public RecursoNoEncontradoException(CodigoError codigo, String mensaje) {
        super(codigo, mensaje);
    }

    /**
     * El crédito no existe o es de otro cliente. Se usa el mismo mensaje en ambos casos: responder 404 en lugar
     * de 403 evita revelar que el crédito de otra persona existe.
     */
    public static RecursoNoEncontradoException credito(CreditoId id) {
        return new RecursoNoEncontradoException(CodigoError.CREDITO_NO_ENCONTRADO, "No existe el crédito " + id);
    }

    /**
     * El intento de pago no existe o es de otro cliente. Responde como un crédito inexistente (mismo código
     * {@code CREDITO_NO_ENCONTRADO}) y con el mismo mensaje en ambos casos, para no revelar que el intento de otra
     * persona existe. El mensaje solo repite el identificador que el propio cliente envió.
     */
    public static RecursoNoEncontradoException intentoPago(IntentoPagoId id) {
        return new RecursoNoEncontradoException(CodigoError.CREDITO_NO_ENCONTRADO,
                "No existe el intento de pago " + id);
    }

    public static RecursoNoEncontradoException cuota(int numero) {
        return new RecursoNoEncontradoException(CodigoError.CUOTA_NO_ENCONTRADA,
                "El crédito no tiene una cuota número " + numero);
    }
}
