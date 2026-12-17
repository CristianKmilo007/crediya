package co.crediya.notificaciones;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Punto de entrada del servicio de notificaciones de CrediYa.
 *
 * <p>{@code @SpringBootApplication} activa tres cosas: la configuración automática (Spring Boot
 * configura la base de datos, RabbitMQ... según las dependencias que encuentra), el escaneo
 * de componentes de este paquete y sus subpaquetes, y la clase como fuente de beans. Es el
 * equivalente al {@code AppModule} raíz y al {@code main.ts} de NestJS.
 *
 * <p>{@code @ConfigurationPropertiesScan} registra las clases {@code @ConfigurationProperties}
 * (configuración tipada que se lee de {@code application.yml} y de variables de entorno).
 *
 * <p>Notificaciones es el contexto delimitado ("bounded context") que avisa al cliente de lo que ocurre con sus
 * solicitudes y créditos: escucha los eventos que publican solicitudes y cartera, guarda una notificación por
 * evento, envía un SMS simulado y deja que el cliente consulte las suyas.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NotificacionesApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificacionesApplication.class, args);
    }
}
