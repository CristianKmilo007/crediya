package co.crediya.notificaciones;

import co.crediya.notificaciones.application.port.out.EnviadorSms;
import co.crediya.notificaciones.domain.ClienteId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * "Ganchos" de prueba para observar y provocar fallos en la aplicación real sin crear un contexto de Spring aparte
 * (cada contexto distinto arrancaría otros contenedores). Se importan desde {@link IntegracionBase}, así que todas las
 * pruebas de integración comparten el mismo contexto.
 *
 * <p>Hay dos ganchos:
 * <ul>
 *   <li><b>Intentos de entrega</b>: un {@link ContainerCustomizer} envuelve el oyente del contenedor. El reintento de
 *       Spring AMQP (que envuelve a su vez al oyente) lo invoca una vez por intento, así que el contador cuenta
 *       exactamente cuántas veces se procesó cada mensaje antes de ir a la DLQ. Se cuenta por {@code message_id}, que
 *       los publicadores fijan igual al {@code eventoId}. Se cuenta en el contenedor y no en el caso de uso porque un
 *       evento con datos inválidos falla antes de llegar al caso de uso.</li>
 *   <li><b>SMS</b>: un {@link BeanPostProcessor} envuelve el {@link EnviadorSms} real en un proxy que delega en él, pero
 *       además registra cada envío, permite ejecutar una acción justo antes de enviar (para comprobar que la
 *       notificación ya estaba guardada) y permite hacerlo fallar una vez.</li>
 * </ul>
 * Sin ganchos activos los envoltorios solo delegan, así que no cambian el comportamiento de las demás pruebas.
 */
public final class GanchosDePrueba {

    /** Un SMS que el servicio intentó enviar. */
    public record SmsEnviado(String clienteId, String texto) {
    }

    private static final Map<String, AtomicInteger> ENTREGAS = new ConcurrentHashMap<>();
    private static final List<SmsEnviado> SMS = new CopyOnWriteArrayList<>();
    private static volatile Consumer<SmsEnviado> antesDeEnviar;
    private static volatile RuntimeException fallarSms;

    private GanchosDePrueba() {
    }

    /** Cuántas veces el contenedor entregó al oyente el mensaje con ese {@code message_id} (= eventoId). */
    public static int entregas(Object eventoId) {
        AtomicInteger contador = ENTREGAS.get(eventoId.toString());
        return contador == null ? 0 : contador.get();
    }

    /** Los SMS que se intentaron enviar a ese cliente, en orden. */
    public static List<SmsEnviado> smsDe(String clienteId) {
        return SMS.stream().filter(s -> s.clienteId().equals(clienteId)).toList();
    }

    /** Programa una acción que se ejecuta justo antes de cada envío de SMS, en el hilo del oyente. */
    public static void antesDeEnviarSms(Consumer<SmsEnviado> accion) {
        antesDeEnviar = accion;
    }

    /** El próximo envío de SMS lanza esta excepción (una sola vez). */
    public static void fallarElProximoSms(RuntimeException excepcion) {
        fallarSms = excepcion;
    }

    /** Quita las acciones pendientes (las pruebas lo llaman en {@code @AfterEach} para no contaminar a otras). */
    public static void limpiar() {
        antesDeEnviar = null;
        fallarSms = null;
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuracion {

        /**
         * Spring Boot aplica a cada contenedor de oyentes los {@code ContainerCustomizer} que encuentra. Aquí se
         * reemplaza el oyente por uno que cuenta y delega en el original.
         */
        @Bean
        ContainerCustomizer<SimpleMessageListenerContainer> contadorDeEntregas() {
            return contenedor -> {
                if (contenedor.getMessageListener() instanceof ChannelAwareMessageListener original) {
                    contenedor.setMessageListener((ChannelAwareMessageListener) (mensaje, canal) -> {
                        String id = mensaje.getMessageProperties().getMessageId();
                        if (id != null) {
                            ENTREGAS.computeIfAbsent(id, k -> new AtomicInteger()).incrementAndGet();
                        }
                        original.onMessage(mensaje, canal);
                    });
                } else {
                    throw new IllegalStateException("No se pudo envolver el oyente: " + contenedor.getMessageListener());
                }
            };
        }

        @Bean
        static BeanPostProcessor envoltorioDelSms() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String nombre) {
                    if (bean instanceof EnviadorSms real) {
                        return envolver(real);
                    }
                    return bean;
                }
            };
        }
    }

    private static EnviadorSms envolver(EnviadorSms real) {
        return (EnviadorSms) Proxy.newProxyInstance(EnviadorSms.class.getClassLoader(),
                new Class<?>[] {EnviadorSms.class}, (proxy, metodo, args) -> {
                    if ("enviar".equals(metodo.getName())) {
                        SmsEnviado sms = new SmsEnviado(((ClienteId) args[0]).valor(), (String) args[1]);
                        SMS.add(sms);
                        Consumer<SmsEnviado> accion = antesDeEnviar;
                        if (accion != null) {
                            accion.accept(sms);
                        }
                        RuntimeException fallo = fallarSms;
                        if (fallo != null) {
                            fallarSms = null;
                            throw fallo;
                        }
                    }
                    try {
                        return metodo.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
