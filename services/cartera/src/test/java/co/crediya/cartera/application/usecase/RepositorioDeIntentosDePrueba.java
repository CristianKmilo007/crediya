package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.out.IntentoPagoRepositoryPort;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.IntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio de intentos en memoria para las pruebas de la confirmación y el reconciliador. Guarda los mismos objetos
 * que recibe (no copias), cuenta los bloqueos y los guardados, y deja engancharse al instante del bloqueo para
 * simular que otra confirmación ganó la carrera entre la consulta a la pasarela y la transacción.
 */
final class RepositorioDeIntentosDePrueba implements IntentoPagoRepositoryPort {

    final List<IntentoPago> intentos = new ArrayList<>();
    int guardados;
    int bloqueos;
    /** Se ejecuta justo antes de entregar el intento bloqueado; sirve para cambiarlo como lo haría otra transacción. */
    Runnable alBloquear = () -> { };
    /** Últimos argumentos de {@link #buscarPendientesConCobro}: desde, hasta y límite. */
    Instant ultimoDesde;
    Instant ultimoHasta;
    int ultimoLimite;

    @Override
    public void guardar(IntentoPago intento) {
        guardados++;
        if (intentos.stream().noneMatch(i -> i.id().equals(intento.id()))) {
            intentos.add(intento);
        }
    }

    @Override
    public Optional<IntentoPago> buscarPorId(IntentoPagoId id) {
        return intentos.stream().filter(i -> i.id().equals(id)).findFirst();
    }

    @Override
    public Optional<IntentoPago> buscarPorIdParaActualizar(IntentoPagoId id) {
        bloqueos++;
        alBloquear.run();
        return buscarPorId(id);
    }

    @Override
    public Optional<IntentoPago> buscarPendiente(CreditoId creditoId, int numeroCuota) {
        return intentos.stream().filter(i -> i.creditoId().equals(creditoId) && i.numeroCuota() == numeroCuota
                && i.estaPendiente()).findFirst();
    }

    @Override
    public List<IntentoPago> buscarPendientesConCobro(Instant creadosDesde, Instant creadosHasta, int limite) {
        ultimoDesde = creadosDesde;
        ultimoHasta = creadosHasta;
        ultimoLimite = limite;
        return intentos.stream()
                .filter(i -> i.estaPendiente() && i.tieneCobro())
                .filter(i -> !i.creadoEn().isBefore(creadosDesde) && i.creadoEn().isBefore(creadosHasta))
                .sorted(Comparator.comparing(IntentoPago::creadoEn))
                .limit(limite)
                .toList();
    }
}
