package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.application.port.out.EventosProcesadosPort;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adaptador de salida del registro de eventos procesados.
 *
 * <p>{@code Propagation.MANDATORY} obliga a que ya exista una transacción abierta (la del caso de uso): el registro
 * debe confirmarse o deshacerse junto con el trabajo que protege. Sin transacción, fallaría en lugar de registrar el
 * evento por separado y romper la idempotencia.
 */
@Component
class EventosProcesadosAdapter implements EventosProcesadosPort {

    private final EventoProcesadoJpaRepository repositorio;

    EventosProcesadosAdapter(EventoProcesadoJpaRepository repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registrar(UUID eventoId, Instant procesadoEn) {
        return repositorio.insertarSiNoExiste(eventoId, procesadoEn) == 1;
    }
}
