package co.crediya.notificaciones.application.port.in;

import co.crediya.notificaciones.domain.Notificacion;

/**
 * Puerto de entrada: guardar la notificación que produjo un evento de dominio y avisar al cliente por SMS.
 *
 * <p>Lo invoca el oyente de RabbitMQ (adaptador de entrada). Es el equivalente a un método de servicio de NestJS que
 * un {@code @EventPattern} llama, pero aquí el contrato es una interfaz de la capa de aplicación: el oyente no
 * conoce la base de datos ni el proveedor de SMS.
 */
public interface RegistrarNotificacionUseCase {

    /** Qué ocurrió con la notificación recibida. */
    enum Resultado {
        /** Era la primera vez que llegaba ese evento: se guardó la notificación y se intentó enviar el SMS. */
        REGISTRADA,
        /** El evento ya se había procesado (RabbitMQ lo entregó repetido): no se guardó ni se envió nada. */
        DUPLICADA
    }

    /**
     * Guarda la notificación y, solo si es nueva, envía el SMS.
     *
     * @param notificacion la notificación que construyó el dominio a partir del evento
     * @return {@link Resultado#REGISTRADA} si era nueva, {@link Resultado#DUPLICADA} si ya existía
     */
    Resultado registrar(Notificacion notificacion);
}
