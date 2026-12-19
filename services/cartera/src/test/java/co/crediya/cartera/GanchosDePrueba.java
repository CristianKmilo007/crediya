package co.crediya.cartera;

import co.crediya.cartera.application.port.in.DesembolsarCreditoUseCase;
import co.crediya.cartera.application.port.out.CreditoRepositoryPort;
import co.crediya.cartera.domain.Credito;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * "Ganchos" de prueba para observar y provocar fallos en la aplicación real sin crear un contexto de Spring aparte
 * (cada contexto distinto arrancaría otros tres contenedores). Se importan desde {@link IntegracionBase}, así que todas
 * las pruebas de integración comparten el mismo contexto.
 *
 * <p>Funciona con un {@link BeanPostProcessor}: Spring le entrega cada bean ya creado y este lo envuelve en un proxy
 * que delega en el original. Es parecido a envolver un proveedor con un "spy" en NestJS, pero sin tocar el código de
 * producción. Hay dos envoltorios:
 * <ul>
 *   <li>{@link DesembolsarCreditoUseCase}: cuenta cuántas veces se entrega cada {@code eventoId} al caso de uso, para
 *       probar que el oyente hace exactamente 3 intentos antes de enviar el mensaje a la DLQ.</li>
 *   <li>{@link CreditoRepositoryPort}: ejecuta, una sola vez, una acción justo antes de guardar. Sirve para provocar
 *       un conflicto de concurrencia o un fallo al confirmar la transacción en un punto exacto.</li>
 * </ul>
 * Sin ganchos activos los proxies solo delegan, así que no cambian el comportamiento de las demás pruebas.
 */
public final class GanchosDePrueba {

    private static final Map<UUID, AtomicInteger> ENTREGAS = new ConcurrentHashMap<>();
    private static volatile Runnable antesDeGuardar;

    private GanchosDePrueba() {
    }

    /** Cuántas veces el oyente entregó ese evento al caso de uso de desembolso. */
    public static int entregas(UUID eventoId) {
        AtomicInteger contador = ENTREGAS.get(eventoId);
        return contador == null ? 0 : contador.get();
    }

    /** Programa una acción que se ejecuta una sola vez, dentro de la transacción, justo antes del próximo guardado. */
    public static void antesDelProximoGuardado(Runnable accion) {
        antesDeGuardar = accion;
    }

    /** Quita cualquier acción pendiente (las pruebas lo llaman en {@code @AfterEach} para no contaminar a otras). */
    public static void limpiar() {
        antesDeGuardar = null;
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuracion {

        @Bean
        static BeanPostProcessor envoltoriosDePrueba() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String nombre) {
                    if (bean instanceof DesembolsarCreditoUseCase caso) {
                        return envolver(DesembolsarCreditoUseCase.class, caso, (metodo, argumentos) -> {
                            if (argumentos != null && argumentos.length == 1
                                    && argumentos[0] instanceof DesembolsarCreditoUseCase.Comando comando) {
                                ENTREGAS.computeIfAbsent(comando.eventoId(), id -> new AtomicInteger()).incrementAndGet();
                            }
                        });
                    }
                    if (bean instanceof CreditoRepositoryPort repositorio) {
                        return envolver(CreditoRepositoryPort.class, repositorio, (metodo, argumentos) -> {
                            if ("guardar".equals(metodo) && argumentos[0] instanceof Credito) {
                                Runnable accion = antesDeGuardar;
                                if (accion != null) {
                                    antesDeGuardar = null;
                                    accion.run();
                                }
                            }
                        });
                    }
                    return bean;
                }
            };
        }
    }

    private interface AntesDeLlamar {
        void ejecutar(String metodo, Object[] argumentos);
    }

    @SuppressWarnings("unchecked")
    private static <T> T envolver(Class<T> interfaz, T objetivo, AntesDeLlamar gancho) {
        return (T) Proxy.newProxyInstance(interfaz.getClassLoader(), new Class<?>[] {interfaz}, (proxy, metodo, args) -> {
            gancho.ejecutar(metodo.getName(), args);
            try {
                return metodo.invoke(objetivo, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }
}
