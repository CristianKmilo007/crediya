package co.crediya.notificaciones.application.usecase;

import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase;
import co.crediya.notificaciones.application.port.out.EnviadorSms;
import co.crediya.notificaciones.application.port.out.NotificacionRepositoryPort;
import co.crediya.notificaciones.domain.Notificacion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Caso de uso: guardar la notificación de un evento y, solo entonces, enviar el SMS.
 *
 * <h3>Orden y garantías</h3>
 * <ol>
 *   <li>{@link NotificacionRepositoryPort#guardarSiNueva} inserta la fila. El adaptador la confirma (commit) antes de
 *       volver y dice si la insertó. Si el evento ya estaba registrado (entrega repetida), devuelve {@code false}:
 *       aquí termina todo, no se envía nada.</li>
 *   <li>Solo con la fila ya confirmada se envía el SMS.</li>
 * </ol>
 *
 * <h3>Por qué esta clase NO es transaccional</h3>
 * Un SMS no se puede deshacer. Si el envío ocurriera dentro de una transacción y esta se revirtiera después, el
 * cliente recibiría un aviso de algo que no quedó registrado (y al reintentar el evento, un segundo SMS). Por eso la
 * escritura se confirma primero y el envío va después, fuera de la transacción. No hace falta el patrón de cartera
 * (una clase sin transacción que llama a otra transaccional): aquí el único trabajo transaccional es UNA instrucción
 * {@code INSERT ... ON CONFLICT DO NOTHING}, que es atómica por sí misma, y el adaptador de persistencia la ejecuta en
 * su propia transacción corta, que se confirma al volver el método. Esta clase, sin transacción, ve el commit ya hecho.
 *
 * <h3>El SMS se envía como máximo una vez</h3>
 * Si el envío falla se escribe una advertencia y NO se relanza la excepción, a propósito: relanzarla haría que RabbitMQ
 * reintentara el evento, pero el reintento encontraría la fila ya guardada (duplicado) y no reenviaría nada, así que
 * solo ocurriría ruido y, al final, el mensaje iría a la cola de mensajes muertos sin necesidad. La notificación queda
 * guardada y visible en la aplicación aunque el SMS se pierda; lo mismo si el proceso cae justo entre el commit y el
 * envío. Dar entrega garantizada de SMS exige otro mecanismo: un proveedor real tendría su propia bandeja de salida
 * (<i>outbox</i>) con reintentos, como la que ya usan solicitudes y cartera para publicar eventos.
 */
public class RegistrarNotificacionService implements RegistrarNotificacionUseCase {

    private static final Logger LOG = LoggerFactory.getLogger(RegistrarNotificacionService.class);

    private final NotificacionRepositoryPort repositorio;
    private final EnviadorSms sms;

    public RegistrarNotificacionService(NotificacionRepositoryPort repositorio, EnviadorSms sms) {
        this.repositorio = repositorio;
        this.sms = sms;
    }

    @Override
    public Resultado registrar(Notificacion notificacion) {
        if (!repositorio.guardarSiNueva(notificacion)) {
            return Resultado.DUPLICADA;
        }
        try {
            sms.enviar(notificacion.clienteId(), notificacion.mensaje());
        } catch (RuntimeException e) {
            // No se relanza: ver "El SMS se envía como máximo una vez" en la documentación de la clase.
            LOG.warn("No se pudo enviar el SMS de la notificación {} (evento {}); queda guardada sin SMS",
                    notificacion.id(), notificacion.eventoId(), e);
        }
        return Resultado.REGISTRADA;
    }
}
