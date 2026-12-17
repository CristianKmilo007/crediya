package co.crediya.notificaciones;

import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Base común de las pruebas de integración (*IT): aplicación completa en un puerto aleatorio con PostgreSQL y
 * RabbitMQ reales en contenedores.
 *
 * <p>Todas las clases *IT heredan exactamente las mismas anotaciones, así que Spring reutiliza un único contexto (y por
 * tanto un único juego de contenedores) en toda la ejecución: arrancar los contenedores cuesta decenas de segundos y no
 * conviene repetirlo en cada clase.
 *
 * <p>El secreto JWT llega por la variable de entorno JWT_SECRET que define el pom para surefire y failsafe. La espera
 * inicial del reintento del oyente baja a 100 ms para que las pruebas de mensajes fallidos no tarden segundos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.rabbitmq.listener.simple.retry.initial-interval=100ms")
@Import(TestcontainersConfiguration.class)
public abstract class IntegracionBase {

    @Autowired
    protected JdbcTemplate jdbc;

    /** Identificador de cliente único por prueba (máximo 20 caracteres, el límite de la columna cliente_id). */
    protected static String clienteUnico(String prefijo) {
        return prefijo + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Inserta una notificación directamente en la tabla (para preparar datos de las pruebas de consulta). */
    protected void insertarNotificacion(String clienteId, String tipo, String mensaje, Instant ocurridoEn) {
        jdbc.update("INSERT INTO notificaciones (id, evento_id, cliente_id, tipo, mensaje, ocurrido_en) "
                + "VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), UUID.randomUUID(), clienteId, tipo, mensaje,
                java.sql.Timestamp.from(ocurridoEn));
    }
}
