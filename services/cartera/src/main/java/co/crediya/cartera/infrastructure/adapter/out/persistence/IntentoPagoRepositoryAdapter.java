package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida: implementa el puerto {@link IntentoPagoRepositoryPort} con JPA.
 */
@Component
class IntentoPagoRepositoryAdapter implements IntentoPagoRepositoryPort {

    /** Índice único parcial que impide dos intentos PENDIENTES para la misma cuota (ver V5). */
    static final String INDICE_PENDIENTE = "uq_intentos_pago_pendiente";

    private final IntentoPagoJpaRepository intentos;
    private final IntentoPagoPersistenceMapper mapper;

    IntentoPagoRepositoryAdapter(IntentoPagoJpaRepository intentos, IntentoPagoPersistenceMapper mapper) {
        this.intentos = intentos;
        this.mapper = mapper;
    }

    /**
     * Inserta o actualiza. {@code saveAndFlush} escribe en la base de datos en este momento, de modo que una
     * violación de restricción se lanza aquí y no al confirmar la transacción. Solo la violación del índice
     * {@value #INDICE_PENDIENTE} se traduce a {@code PAGO_EN_CURSO}; cualquier otra se propaga sin cambios, porque
     * sería un error distinto (por ejemplo, un crédito inexistente o un cobro de la pasarela repetido).
     */
    @Override
    public void guardar(IntentoPago intento) {
        IntentoPagoEntity entidad = intentos.findById(intento.id().valor()).orElseGet(IntentoPagoEntity::new);
        mapper.copiarAEntidad(intento, entidad);
        try {
            intentos.saveAndFlush(entidad);
        } catch (DataIntegrityViolationException e) {
            if (violaIndicePendiente(e)) {
                throw new ConflictoDeEstadoException(CodigoError.PAGO_EN_CURSO,
                        "Ya hay un pago en curso para la cuota " + intento.numeroCuota() + " de este crédito");
            }
            throw e;
        }
    }

    @Override
    public Optional<IntentoPago> buscarPorId(IntentoPagoId id) {
        return intentos.findById(id.valor()).map(mapper::aDominio);
    }

    @Override
    public Optional<IntentoPago> buscarPorIdParaActualizar(IntentoPagoId id) {
        return intentos.buscarBloqueando(id.valor()).map(mapper::aDominio);
    }

    @Override
    public Optional<IntentoPago> buscarPendiente(CreditoId creditoId, int numeroCuota) {
        return intentos.findByCreditoIdAndNumeroCuotaAndEstado(creditoId.valor(), numeroCuota,
                EstadoIntentoPago.PENDIENTE).map(mapper::aDominio);
    }

    @Override
    public List<IntentoPago> buscarPendientesConCobro(Instant creadosDesde, Instant creadosHasta, int limite) {
        return intentos.buscarPendientesConCobro(creadosDesde, creadosHasta, PageRequest.of(0, limite)).stream()
                .map(mapper::aDominio).toList();
    }

    /**
     * Recorre la cadena de causas buscando una violación de restricción de Hibernate cuyo nombre de restricción sea
     * el del índice de pendientes; así no se confunde con otra violación de integridad.
     */
    private static boolean violaIndicePendiente(Throwable error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause()) {
            if (causa instanceof ConstraintViolationException cv
                    && INDICE_PENDIENTE.equalsIgnoreCase(cv.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
