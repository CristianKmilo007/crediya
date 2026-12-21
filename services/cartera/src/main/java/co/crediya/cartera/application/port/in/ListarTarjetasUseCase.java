package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Tarjeta;
import java.util.List;

/** Puerto de entrada: un cliente consulta las tarjetas que tiene guardadas en la pasarela. */
public interface ListarTarjetasUseCase {

    /** Las tarjetas del cliente; vacía si no tiene ninguna (sin llamar a la pasarela si nunca guardó una). */
    List<Tarjeta> listar(ClienteId clienteId);
}
