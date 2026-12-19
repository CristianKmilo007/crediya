package co.crediya.solicitudes;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Contenedores efímeros para las pruebas de integración (*IT): PostgreSQL, Redis y RabbitMQ reales,
 * con las mismas imágenes que docker-compose.yml.
 *
 * <p>Testcontainers arranca cada contenedor en un puerto aleatorio y {@code @ServiceConnection}
 * le dice a Spring Boot que use ese puerto automáticamente (sin escribir URLs a mano). Los contenedores
 * se destruyen al terminar. Es lo más cercano a "levantar la infraestructura real dentro de Jest".
 *
 * <p>Son beans de la configuración de pruebas: todas las clases *IT que la importan comparten el
 * mismo contexto de Spring (y por tanto los mismos contenedores), lo que evita arrancarlos varias veces.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitContainer() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management-alpine"));
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
    }
}
