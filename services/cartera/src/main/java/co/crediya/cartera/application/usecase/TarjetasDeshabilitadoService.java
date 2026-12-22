package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.EliminarTarjetaUseCase;
import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.in.ListarTarjetasUseCase;
import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;

/**
 * Tarjetas cuando no están disponibles ({@code PAGOS_PASARELA=simulada}, u {@code openpay} sin
 * {@code OPENPAY_PUBLIC_KEY}): cada caso de uso (también el de pagar con una tarjeta) rechaza toda petición con 409 TARJETAS_NO_DISPONIBLES. Así los endpoints
 * existen siempre y el cliente recibe una explicación, en lugar de un 404 que no dice qué pasó.
 *
 * <p>Son cuatro objetos distintos (uno por caso de uso) y no una sola clase que implemente los cuatro puertos: Spring
 * decide qué bean inyectar por el tipo real de cada objeto, y uno solo que sirviera a los cuatro puertos sería ambiguo.
 */
public class TarjetasDeshabilitadoService {

    /** Mensaje del 409. */
    public static final String MENSAJE = "Guardar tarjetas no está disponible en este ambiente.";

    private TarjetasDeshabilitadoService() {
        // Solo fábricas estáticas.
    }

    /** El caso de uso de guardar una tarjeta, que siempre responde 409. */
    public static GuardarTarjetaUseCase guardar() {
        return (clienteId, nombreCliente, tokenId, deviceSessionId) -> {
            throw noDisponible();
        };
    }

    /** El caso de uso de listar las tarjetas, que siempre responde 409. */
    public static ListarTarjetasUseCase listar() {
        return clienteId -> {
            throw noDisponible();
        };
    }

    /** El caso de uso de borrar una tarjeta, que siempre responde 409. */
    public static EliminarTarjetaUseCase eliminar() {
        return (clienteId, tarjetaId) -> {
            throw noDisponible();
        };
    }

    /** El caso de uso de pagar con una tarjeta guardada, que siempre responde 409. */
    public static PagarConTarjetaUseCase pagar() {
        return (creditoId, clienteId, numeroCuota, tarjetaId, deviceSessionId) -> {
            throw noDisponible();
        };
    }

    private static ConflictoDeEstadoException noDisponible() {
        return new ConflictoDeEstadoException(CodigoError.TARJETAS_NO_DISPONIBLES, MENSAJE);
    }
}
