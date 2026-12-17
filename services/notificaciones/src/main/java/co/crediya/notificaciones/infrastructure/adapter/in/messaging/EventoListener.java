package co.crediya.notificaciones.infrastructure.adapter.in.messaging;

import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase;
import co.crediya.notificaciones.application.port.in.RegistrarNotificacionUseCase.Resultado;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Dinero;
import co.crediya.notificaciones.domain.Notificacion;
import co.crediya.notificaciones.infrastructure.config.RabbitConfig;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador de entrada: escucha la cola {@code notificaciones.eventos} y convierte cada evento de dominio conocido en
 * una {@link Notificacion}, que entrega al caso de uso.
 *
 * <p>Es el equivalente a un controlador de mensajes de NestJS ({@code @EventPattern('solicitud.aprobada')} con el
 * transporte de RabbitMQ). Hace solo traducción: de bytes JSON a objetos del dominio. El texto del mensaje lo escribe el
 * dominio.
 *
 * <h3>Eventos que entiende (campo {@code tipo} del sobre)</h3>
 * <ul>
 *   <li>{@code solicitud.aprobada}: {@code solicitudId, clienteId, monto, plazoMeses, tasaEfectivaAnual, cuotaMensual}</li>
 *   <li>{@code solicitud.rechazada}: {@code solicitudId, clienteId, motivo}</li>
 *   <li>{@code credito.desembolsado}: {@code creditoId, solicitudId, clienteId, monto}</li>
 *   <li>{@code pago.aplicado}: {@code creditoId, clienteId, numeroCuota, valor, saldoPendiente}</li>
 * </ul>
 *
 * <h3>Qué pasa con cada caso</h3>
 * <ul>
 *   <li><b>Tipo desconocido</b> (un evento futuro que coincide con un comodín del enlace): se confirma ("ack") y se
 *       ignora con una línea INFO. No es un error: así un evento nuevo nunca termina en la cola de mensajes muertos.</li>
 *   <li><b>Tipo conocido con datos inválidos</b> (JSON mal formado, campo faltante, identificador que no es UUID,
 *       {@code clienteId} vacío o de más de 20 caracteres...): lanza una excepción. La configuración de reintentos del
 *       contenedor ({@code spring.rabbitmq.listener.simple.retry}) lo entrega hasta 3 veces en total con espera
 *       exponencial; si sigue fallando, lo rechaza SIN reencolar y RabbitMQ lo envía a
 *       {@code notificaciones.eventos.dlq}. Así un mensaje "venenoso" no bloquea la cola.</li>
 *   <li><b>Evento repetido:</b> lo resuelve el caso de uso (la base de datos tiene {@code evento_id} UNIQUE); aquí termina
 *       con éxito y el mensaje se confirma.</li>
 * </ul>
 *
 * <p>El mensaje se recibe como bytes crudos ({@link Message}) y se interpreta con el {@link JsonMapper} de Spring
 * (Jackson 3), para leer los montos como {@code BigDecimal}, sin pasar por {@code double}.
 */
@Component
class EventoListener {

    private static final Logger LOG = LoggerFactory.getLogger(EventoListener.class);

    private final RegistrarNotificacionUseCase registrar;
    private final JsonMapper json;

    EventoListener(RegistrarNotificacionUseCase registrar, JsonMapper json) {
        this.registrar = registrar;
        this.json = json;
    }

    @RabbitListener(queues = RabbitConfig.COLA_EVENTOS)
    void recibir(Message mensaje) {
        Optional<Notificacion> notificacion = convertir(new String(mensaje.getBody(), StandardCharsets.UTF_8));
        if (notificacion.isEmpty()) {
            return;
        }
        Notificacion n = notificacion.get();
        Resultado resultado = registrar.registrar(n);
        if (resultado == Resultado.REGISTRADA) {
            LOG.info("Notificación {} registrada para el cliente {} (evento {})", n.tipo(), n.clienteId().valor(),
                    n.eventoId());
        } else {
            LOG.info("Evento {} ignorado: ya estaba procesado", n.eventoId());
        }
    }

    /**
     * Lee el sobre {@code {eventoId, tipo, ocurridoEn, datos}} y arma la notificación con tipos del dominio.
     *
     * @return la notificación, o vacío si el tipo del evento no es conocido (se ignora)
     * @throws RuntimeException si el evento es de un tipo conocido pero sus datos no son válidos
     */
    Optional<Notificacion> convertir(String cuerpo) {
        JsonNode sobre = json.readTree(cuerpo);
        if (!sobre.isObject()) {
            throw new IllegalArgumentException("El evento no es un objeto JSON");
        }
        String tipo = texto(sobre, "tipo");
        // Un tipo desconocido se descarta ANTES de validar el resto: no sabemos qué campos le corresponden.
        if (!esTipoConocido(tipo)) {
            LOG.info("Evento de tipo desconocido \"{}\" ignorado (no genera notificación)", tipo);
            return Optional.empty();
        }
        UUID eventoId = UUID.fromString(texto(sobre, "eventoId"));
        Instant ocurridoEn = Instant.parse(texto(sobre, "ocurridoEn"));
        JsonNode datos = sobre.path("datos");
        if (!datos.isObject()) {
            throw new IllegalArgumentException("El evento no trae el objeto \"datos\"");
        }
        ClienteId cliente = new ClienteId(texto(datos, "clienteId"));
        return Optional.of(switch (tipo) {
            case "solicitud.aprobada" -> {
                texto(datos, "solicitudId");
                entero(datos, "plazoMeses");
                numero(datos, "tasaEfectivaAnual");
                yield Notificacion.solicitudAprobada(eventoId, ocurridoEn, cliente, dinero(datos, "monto"),
                        dinero(datos, "cuotaMensual"));
            }
            case "solicitud.rechazada" -> {
                texto(datos, "solicitudId");
                yield Notificacion.solicitudRechazada(eventoId, ocurridoEn, cliente, texto(datos, "motivo"));
            }
            case "credito.desembolsado" -> {
                texto(datos, "creditoId");
                texto(datos, "solicitudId");
                yield Notificacion.creditoDesembolsado(eventoId, ocurridoEn, cliente, dinero(datos, "monto"));
            }
            case "pago.aplicado" -> {
                texto(datos, "creditoId");
                yield Notificacion.pagoAplicado(eventoId, ocurridoEn, cliente, entero(datos, "numeroCuota"),
                        dinero(datos, "valor"), dinero(datos, "saldoPendiente"));
            }
            default -> throw new IllegalStateException("Tipo no manejado: " + tipo);
        });
    }

    private static boolean esTipoConocido(String tipo) {
        return switch (tipo) {
            case "solicitud.aprobada", "solicitud.rechazada", "credito.desembolsado", "pago.aplicado" -> true;
            default -> false;
        };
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

    private static Dinero dinero(JsonNode nodo, String campo) {
        return new Dinero(numero(nodo, campo));
    }

    private static int entero(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (!valor.isIntegralNumber()) {
            throw new IllegalArgumentException("Falta el campo entero \"" + campo + "\"");
        }
        return valor.asInt();
    }
}
