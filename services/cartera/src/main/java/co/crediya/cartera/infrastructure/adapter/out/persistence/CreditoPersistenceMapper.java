package co.crediya.cartera.infrastructure.adapter.out.persistence;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Cuota;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.Movimiento;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Convierte entre el agregado de dominio y las entidades JPA, a mano (sin MapStruct) para que se vea
 * exactamente qué campo va a cuál.
 */
@Component
class CreditoPersistenceMapper {

    Credito aDominio(CreditoEntity e) {
        List<Cuota> cuotas = e.cuotas.stream()
                .map(c -> Cuota.reconstituir(c.numero, c.fechaVencimiento, new Dinero(c.valor), new Dinero(c.capital),
                        new Dinero(c.interes), c.estado, c.pagadaEn))
                .toList();
        return Credito.reconstituir(
                new CreditoId(e.id),
                new SolicitudId(e.solicitudId),
                new ClienteId(e.clienteId),
                new Dinero(e.monto),
                e.plazoMeses,
                new TasaInteres(e.tasaEfectivaAnual),
                new Dinero(e.cuotaMensual),
                e.desembolsadoEn,
                e.estado,
                cuotas);
    }

    /**
     * Copia los datos del dominio sobre una entidad (nueva o ya cargada de la base de datos).
     *
     * <p>Si la entidad ya tiene cuotas se actualizan las existentes (estado y fecha de pago, lo único que cambia
     * después del desembolso); si no tiene, se crean todas. Reutilizar las entidades cargadas es lo que permite a
     * JPA detectar qué cambió y emitir solo los UPDATE necesarios.
     */
    void copiarAEntidad(Credito c, CreditoEntity e) {
        e.id = c.id().valor();
        e.solicitudId = c.solicitudId().valor();
        e.clienteId = c.clienteId().valor();
        e.monto = c.monto().valor();
        e.plazoMeses = c.plazoMeses();
        e.tasaEfectivaAnual = c.tasa().efectivaAnualPorcentaje();
        e.cuotaMensual = c.cuotaMensual().valor();
        e.saldoPendiente = c.saldoPendiente().valor();
        e.estado = c.estado();
        e.desembolsadoEn = c.desembolsadoEn();
        if (e.cuotas.isEmpty()) {
            for (Cuota cuota : c.cuotas()) {
                CuotaEntity nueva = new CuotaEntity();
                nueva.id = UUID.randomUUID();
                nueva.credito = e;
                nueva.numero = cuota.numero();
                nueva.fechaVencimiento = cuota.fechaVencimiento();
                nueva.valor = cuota.valor().valor();
                nueva.capital = cuota.capital().valor();
                nueva.interes = cuota.interes().valor();
                nueva.estado = cuota.estado();
                nueva.pagadaEn = cuota.pagadaEn();
                e.cuotas.add(nueva);
            }
        } else {
            for (CuotaEntity existente : e.cuotas) {
                Cuota cuota = c.cuotas().get(existente.numero - 1);
                existente.estado = cuota.estado();
                existente.pagadaEn = cuota.pagadaEn();
            }
        }
    }

    MovimientoEntity aEntidad(CreditoId creditoId, Movimiento m) {
        MovimientoEntity e = new MovimientoEntity();
        e.id = m.id();
        e.creditoId = creditoId.valor();
        e.tipo = m.tipo();
        e.valor = m.valor().valor();
        e.saldoDespues = m.saldoDespues().valor();
        e.ocurridoEn = m.ocurridoEn();
        e.numeroCuota = m.numeroCuota();
        return e;
    }

    Movimiento aDominio(MovimientoEntity e) {
        return new Movimiento(e.id, e.tipo, new Dinero(e.valor), new Dinero(e.saldoDespues), e.ocurridoEn,
                e.numeroCuota);
    }
}
