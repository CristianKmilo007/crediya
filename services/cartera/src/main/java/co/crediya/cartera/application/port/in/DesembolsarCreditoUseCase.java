package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import java.util.UUID;

/**
 * Puerto de entrada: desembolsar un crédito a partir de una solicitud aprobada.
 *
 * <p>Lo invoca el oyente de RabbitMQ al recibir {@code solicitud.aprobada}. Es idempotente: recibir dos veces
 * el mismo evento (RabbitMQ entrega "al menos una vez") o dos eventos de la misma solicitud crea un solo crédito.
 */
public interface DesembolsarCreditoUseCase {

    Resultado desembolsar(Comando comando);

    /**
     * Datos del evento {@code solicitud.aprobada} ya convertidos a tipos del dominio.
     *
     * @param eventoId     identificador del evento, para no procesarlo dos veces
     * @param cuotaMensual la cuota que el cliente aceptó; el calendario se construye con ella
     */
    record Comando(UUID eventoId, SolicitudId solicitudId, ClienteId clienteId, Dinero monto, int plazoMeses,
                   TasaInteres tasa, Dinero cuotaMensual) {
    }

    /** Qué ocurrió con el evento. Solo {@code DESEMBOLSADO} crea un crédito; los demás son repeticiones ignoradas. */
    enum Resultado {
        DESEMBOLSADO,
        EVENTO_YA_PROCESADO,
        SOLICITUD_YA_DESEMBOLSADA
    }
}
