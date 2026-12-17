package co.crediya.solicitudes.application.port.out;

import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import java.util.List;
import java.util.Optional;

/**
 * Puerto de salida: almacenamiento de solicitudes.
 *
 * <p>La aplicación define lo que necesita y la infraestructura lo implementa (inversión de
 * dependencias). Es como una interfaz de repositorio en NestJS que el servicio inyecta por token,
 * sin saber si detrás hay TypeORM, Prisma o memoria.
 */
public interface SolicitudRepositoryPort {

    /** Inserta o actualiza la solicitud y devuelve el estado guardado. */
    Solicitud guardar(Solicitud solicitud);

    Optional<Solicitud> buscarPorId(SolicitudId id);

    /** Solicitudes de un cliente, la más reciente primero. */
    List<Solicitud> buscarPorCliente(ClienteId clienteId);

    /** Solicitudes en un estado, la más antigua primero. */
    List<Solicitud> buscarPorEstado(EstadoSolicitud estado);
}
