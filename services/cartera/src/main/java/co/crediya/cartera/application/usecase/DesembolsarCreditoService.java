package co.crediya.cartera.application.usecase;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.application.port.out.EventosProcesadosPort;
import co.crediya.cartera.application.port.out.PublicadorEventosPort;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import java.time.Clock;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caso de uso: desembolsar un crédito cuando se aprueba una solicitud.
 *
 * <p>Registrar el evento como procesado, crear el crédito con su calendario, guardar sus movimientos y dejar el
 * evento {@code credito.desembolsado} en la bandeja de salida ocurren en UNA sola transacción: o todo o nada.
 *
 * <p><b>Idempotencia en dos capas</b> (RabbitMQ entrega "al menos una vez"):
 * <ol>
 *   <li>El {@code eventoId} se registra primero; si ya estaba, el evento es una repetición y se ignora.</li>
 *   <li>Si llega otro evento (otro {@code eventoId}) de una solicitud que ya tiene crédito, también se ignora.
 *       La restricción UNIQUE de {@code creditos.solicitud_id} en la base de datos respalda esta regla frente
 *       a dos eventos simultáneos: uno de los dos falla al confirmar y, al reintentarse, entra por esta rama.</li>
 * </ol>
 */
public class DesembolsarCreditoService implements DesembolsarCreditoUseCase {

    private final CreditoRepositoryPort repositorio;
    private final EventosProcesadosPort eventosProcesados;
    private final PublicadorEventosPort publicador;
    private final Clock reloj;

    public DesembolsarCreditoService(CreditoRepositoryPort repositorio, EventosProcesadosPort eventosProcesados,
                                     PublicadorEventosPort publicador, Clock reloj) {
        this.repositorio = repositorio;
        this.eventosProcesados = eventosProcesados;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public Resultado desembolsar(Comando comando) {
        Instant ahora = reloj.instant();
        if (!eventosProcesados.registrar(comando.eventoId(), ahora)) {
            return Resultado.EVENTO_YA_PROCESADO;
        }
        if (repositorio.existePorSolicitud(comando.solicitudId())) {
            return Resultado.SOLICITUD_YA_DESEMBOLSADA;
        }
        Credito credito = Credito.desembolsar(CreditoId.nuevo(), comando.solicitudId(), comando.clienteId(),
                comando.monto(), comando.plazoMeses(), comando.tasa(), comando.cuotaMensual(), ahora);
        repositorio.guardar(credito);
        publicador.publicar(credito.extraerEventos());
        return Resultado.DESEMBOLSADO;
    }
}
