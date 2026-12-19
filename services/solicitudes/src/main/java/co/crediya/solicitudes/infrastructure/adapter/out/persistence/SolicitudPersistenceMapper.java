package co.crediya.solicitudes.infrastructure.adapter.out.persistence;

import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import co.crediya.solicitudes.domain.TasaInteres;
import org.springframework.stereotype.Component;

/**
 * Convierte entre el agregado de dominio y la entidad JPA, a mano (sin MapStruct) para que se vea
 * exactamente qué campo va a cuál.
 */
@Component
class SolicitudPersistenceMapper {

    Solicitud aDominio(SolicitudEntity e) {
        return Solicitud.reconstituir(
                new SolicitudId(e.id),
                new ClienteId(e.clienteId),
                new Dinero(e.monto),
                new PlazoMeses(e.plazoMeses),
                new Dinero(e.ingresosMensuales),
                new TasaInteres(e.tasaEfectivaAnual),
                new Dinero(e.cuotaMensual),
                e.creadaEn,
                e.estado,
                e.motivoRechazo,
                e.resueltaEn);
    }

    /** Copia los datos del dominio sobre una entidad (nueva o ya cargada de la base de datos). */
    void copiarAEntidad(Solicitud s, SolicitudEntity e) {
        e.id = s.id().valor();
        e.clienteId = s.clienteId().valor();
        e.monto = s.monto().valor();
        e.plazoMeses = s.plazo().meses();
        e.ingresosMensuales = s.ingresosMensuales().valor();
        e.tasaEfectivaAnual = s.tasa().efectivaAnualPorcentaje();
        e.cuotaMensual = s.cuotaMensual().valor();
        e.estado = s.estado();
        e.motivoRechazo = s.motivoRechazo();
        e.creadaEn = s.creadaEn();
        e.resueltaEn = s.resueltaEn();
    }
}
