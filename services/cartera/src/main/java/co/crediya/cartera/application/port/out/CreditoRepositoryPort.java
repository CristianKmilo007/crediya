package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.SolicitudId;
import java.util.List;
import java.util.Optional;

/**
 * Puerto de salida: guardar y consultar créditos. La aplicación define qué necesita; la infraestructura decide
 * cómo (aquí JPA y PostgreSQL). Es el equivalente a una interfaz de repositorio inyectada por token en NestJS.
 */
public interface CreditoRepositoryPort {

    /**
     * Inserta o actualiza el crédito y guarda sus movimientos nuevos. Si otra transacción modificó el crédito
     * mientras tanto, lanza una excepción de concurrencia (409 CONFLICTO_CONCURRENCIA); el cambio se escribe a la
     * base de datos en esta llamada, no al final de la transacción.
     */
    Credito guardar(Credito credito);

    Optional<Credito> buscarPorId(CreditoId id);

    /** Créditos del cliente, el más reciente primero. */
    List<Credito> buscarPorCliente(ClienteId clienteId);

    boolean existePorSolicitud(SolicitudId solicitudId);

    /** Indica si el crédito existe y pertenece al cliente, sin cargar sus cuotas. */
    boolean existeDeCliente(CreditoId id, ClienteId clienteId);
}
