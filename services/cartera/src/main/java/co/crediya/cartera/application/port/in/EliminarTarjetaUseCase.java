package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;

/** Puerto de entrada: un cliente borra una de sus tarjetas guardadas. */
public interface EliminarTarjetaUseCase {

    /**
     * @throws co.crediya.cartera.domain.RecursoNoEncontradoException si el cliente no tiene esa tarjeta (la de otro
     *         cliente responde igual, para no revelar que existe)
     */
    void eliminar(ClienteId clienteId, String tarjetaId);
}
