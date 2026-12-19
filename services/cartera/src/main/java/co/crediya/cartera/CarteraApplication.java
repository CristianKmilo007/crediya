package co.crediya.cartera;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Punto de entrada del servicio de cartera de CrediYa.
 *
 * <p>{@code @SpringBootApplication} activa tres cosas: la configuración automática (Spring Boot
 * configura la base de datos, Redis, RabbitMQ... según las dependencias que encuentra), el escaneo
 * de componentes de este paquete y sus subpaquetes, y la clase como fuente de beans. Es el
 * equivalente al {@code AppModule} raíz y al {@code main.ts} de NestJS.
 *
 * <p>{@code @ConfigurationPropertiesScan} registra las clases {@code @ConfigurationProperties}
 * (configuración tipada que se lee de {@code application.yml} y de variables de entorno).
 *
 * <p>Cartera es el contexto delimitado ("bounded context") que administra los créditos ya desembolsados:
 * su calendario de cuotas, los pagos y el historial de movimientos.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CarteraApplication {

    public static void main(String[] args) {
        SpringApplication.run(CarteraApplication.class, args);
    }
}
