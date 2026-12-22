package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import org.springframework.stereotype.Component;

/**
 * Traduce entre el {@link IntentoPago} del dominio y su {@link IntentoPagoEntity} de JPA, en los dos sentidos.
 * No contiene reglas de negocio: las validaciones viven en el dominio y se aplican al reconstruir el objeto.
 */
@Component
class IntentoPagoPersistenceMapper {

    /** Copia todos los campos del dominio a la entidad (nueva o ya cargada de la base de datos). */
    void copiarAEntidad(IntentoPago intento, IntentoPagoEntity entidad) {
        entidad.id = intento.id().valor();
        entidad.creditoId = intento.creditoId().valor();
        entidad.clienteId = intento.clienteId().valor();
        entidad.numeroCuota = intento.numeroCuota();
        entidad.valor = intento.valor().valor();
        entidad.pasarela = intento.pasarela();
        entidad.metodoPago = intento.metodoPago();
        entidad.estado = intento.estado();
        entidad.transaccionId = intento.transaccionId();
        entidad.urlPago = intento.urlPago();
        entidad.motivo = intento.motivo();
        entidad.creadoEn = intento.creadoEn();
        entidad.actualizadoEn = intento.actualizadoEn();
    }

    IntentoPago aDominio(IntentoPagoEntity entidad) {
        return IntentoPago.reconstituir(new IntentoPagoId(entidad.id), new CreditoId(entidad.creditoId),
                new ClienteId(entidad.clienteId), entidad.numeroCuota, new Dinero(entidad.valor), entidad.pasarela,
                entidad.metodoPago, entidad.estado, entidad.transaccionId, entidad.urlPago, entidad.motivo,
                entidad.creadoEn, entidad.actualizadoEn);
    }
}
