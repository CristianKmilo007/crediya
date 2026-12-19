package co.crediya.cartera.infrastructure.adapter.in.messaging;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase.Comando;
import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase.Resultado;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import co.crediya.cartera.infrastructure.config.RabbitConfig;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador de entrada: escucha la cola {@code cartera.solicitud-aprobada} y, por cada evento
 * {@code solicitud.aprobada}, pide al caso de uso que desembolse el crédito.
 *
 * <p>Es el equivalente a un controlador de mensajes de NestJS ({@code @EventPattern('solicitud.aprobada')} con el
 * transporte de RabbitMQ). Hace solo traducción: de bytes JSON a un {@link Comando} del caso de uso.
 *
 * <h3>Qué pasa si falla</h3>
 * Cualquier excepción (JSON mal formado, campo faltante, valor inválido, base de datos caída) sale de este método.
 * La configuración de reintentos del contenedor ({@code spring.rabbitmq.listener.simple.retry}) vuelve a entregar el
 * mensaje hasta 3 veces en total con espera exponencial; si sigue fallando, lo rechaza SIN reencolar y RabbitMQ lo
 * envía a {@code cartera.solicitud-aprobada.dlq} (ver {@link RabbitConfig}). Así un mensaje "venenoso" no
 * bloquea la cola.
 *
 * <p>La idempotencia (evento repetido) la resuelve el caso de uso; aquí un evento repetido termina con éxito y el
 * mensaje se confirma ("ack").
 *
 * <p>El mensaje se recibe como bytes crudos ({@link Message}) y se interpreta con el {@link JsonMapper} de Spring
 * (Jackson 3), para controlar exactamente cómo se leen los montos (como {@code BigDecimal}, sin pasar por
 * {@code double}).
 */
@Component
class SolicitudAprobadaListener {

    private static final Logger LOG = LoggerFactory.getLogger(SolicitudAprobadaListener.class);

    private final DesembolsarCreditoUseCase desembolsar;
    private final JsonMapper json;

    SolicitudAprobadaListener(DesembolsarCreditoUseCase desembolsar, JsonMapper json) {
        this.desembolsar = desembolsar;
        this.json = json;
    }

    @RabbitListener(queues = RabbitConfig.COLA_SOLICITUD_APROBADA)
    void recibir(Message mensaje) {
        Comando comando = convertir(new String(mensaje.getBody(), StandardCharsets.UTF_8));
        Resultado resultado = desembolsar.desembolsar(comando);
        if (resultado == Resultado.DESEMBOLSADO) {
            LOG.info("Crédito desembolsado para la solicitud {} (evento {})", comando.solicitudId(), comando.eventoId());
        } else {
            LOG.info("Evento {} ignorado ({}): ya estaba procesado", comando.eventoId(), resultado);
        }
    }

    /** Lee el sobre {@code {eventoId, tipo, ocurridoEn, datos}} y arma el comando con tipos del dominio. */
    Comando convertir(String cuerpo) {
        JsonNode sobre = json.readTree(cuerpo);
        JsonNode datos = sobre.path("datos");
        if (!datos.isObject()) {
            throw new IllegalArgumentException("El evento no trae el objeto \"datos\"");
        }
        return new Comando(
                UUID.fromString(texto(sobre, "eventoId")),
                SolicitudId.de(texto(datos, "solicitudId")),
                new ClienteId(texto(datos, "clienteId")),
                new Dinero(numero(datos, "monto")),
                entero(datos, "plazoMeses"),
                new TasaInteres(numero(datos, "tasaEfectivaAnual")),
                new Dinero(numero(datos, "cuotaMensual")));
    }

    private static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (!valor.isString()) {
            throw new IllegalArgumentException("Falta el campo de texto \"" + campo + "\"");
        }
        return valor.asString();
    }

    private static BigDecimal numero(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (!valor.isNumber()) {
            throw new IllegalArgumentException("Falta el campo numérico \"" + campo + "\"");
        }
        return valor.decimalValue();
    }

    private static int entero(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (!valor.isIntegralNumber()) {
            throw new IllegalArgumentException("Falta el campo entero \"" + campo + "\"");
        }
        return valor.asInt();
    }
}
