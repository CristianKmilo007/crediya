package co.crediya.notificaciones.infrastructure.adapter.out.persistence;

import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import co.crediya.notificaciones.domain.TipoNotificacion;

/**
 * Traduce una fila de la base de datos al objeto del dominio. Está escrito a mano (sin MapStruct) para que sea fácil
 * de leer: es una sola conversión. La dirección contraria no hace falta: el insert recibe los valores del dominio
 * directamente como parámetros.
 */
final class NotificacionPersistenceMapper {

    private NotificacionPersistenceMapper() {
    }

    static Notificacion aDominio(NotificacionEntity fila) {
        return new Notificacion(fila.id, fila.eventoId, new ClienteId(fila.clienteId),
                TipoNotificacion.valueOf(fila.tipo), fila.mensaje, fila.ocurridoEn);
    }
}
