package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.CrediYaException;

/**
 * La pasarela de pagos no pudo atender la solicitud: no respondió a tiempo, devolvió un error o no entregó los datos
 * esperados. HTTP 503.
 *
 * <p>El mensaje es seguro para mostrarlo al cliente: no incluye códigos de error del proveedor, direcciones ni
 * llaves. El detalle técnico lo registra el adaptador en el registro del servidor.
 */
public class PasarelaNoDisponibleException extends CrediYaException {

    /** Mensaje fijo y apto para el cliente. */
    public static final String MENSAJE =
            "La pasarela de pagos no está disponible en este momento. Intente de nuevo en unos minutos.";

    public PasarelaNoDisponibleException() {
        super(CodigoError.PASARELA_NO_DISPONIBLE, MENSAJE);
    }

    /** Igual que el constructor sin argumentos, conservando la causa técnica (por ejemplo, un fallo de red). */
    public PasarelaNoDisponibleException(Throwable causa) {
        super(CodigoError.PASARELA_NO_DISPONIBLE, MENSAJE);
        initCause(causa);
    }
}
