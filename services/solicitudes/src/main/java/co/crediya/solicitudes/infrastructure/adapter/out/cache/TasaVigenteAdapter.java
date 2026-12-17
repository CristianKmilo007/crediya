package co.crediya.solicitudes.infrastructure.adapter.out.cache;

import co.crediya.solicitudes.application.port.out.TasaVigentePort;
import co.crediya.solicitudes.domain.TasaInteres;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: implementa {@link TasaVigentePort} con la tasa de la base de datos.
 */
@Component
class TasaVigenteAdapter implements TasaVigentePort {

    private final TasaVigenteLector lector;

    TasaVigenteAdapter(TasaVigenteLector lector) {
        this.lector = lector;
    }

    @Override
    public TasaInteres obtener() {
        return new TasaInteres(lector.porcentajeEfectivoAnual());
    }
}
