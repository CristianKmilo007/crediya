package co.crediya.notificaciones.infrastructure.adapter.out.sms;

import co.crediya.notificaciones.application.port.out.EnviadorSms;
import co.crediya.notificaciones.domain.ClienteId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Adaptador de salida que SIMULA el envío de SMS: en lugar de llamar a un proveedor, escribe una línea INFO en el
 * registro por cada mensaje. Así la demostración se ve en la consola sin contratar un servicio.
 *
 * <p>Para usar un proveedor real (Twilio, un agregador de SMS bancarios) bastaría con otra clase que implemente
 * {@link EnviadorSms} y llame a su API; el caso de uso no cambiaría. Es el mismo principio que cambiar un proveedor de
 * NestJS por otro que cumple la misma interfaz. Un proveedor real, además, tendría su propia bandeja de salida con
 * reintentos (ver {@code RegistrarNotificacionService}).
 */
@Component
class EnviadorSmsLogAdapter implements EnviadorSms {

    private static final Logger LOG = LoggerFactory.getLogger(EnviadorSmsLogAdapter.class);

    @Override
    public void enviar(ClienteId destinatario, String texto) {
        LOG.info("SMS simulado para el cliente {}: {}", destinatario.valor(), texto);
    }
}
