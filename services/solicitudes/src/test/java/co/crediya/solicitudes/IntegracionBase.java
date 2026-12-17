package co.crediya.solicitudes;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Base común de las pruebas de integración (*IT): aplicación completa en un puerto aleatorio con
 * PostgreSQL, Redis y RabbitMQ reales en contenedores.
 *
 * <p>Todas las clases *IT heredan exactamente las mismas anotaciones, así que Spring reutiliza un único
 * contexto (y por tanto un único juego de contenedores) en toda la ejecución: arrancar tres contenedores
 * cuesta decenas de segundos y no conviene repetirlo en cada clase.
 *
 * <p>El límite de simulaciones se fija en 3 por minuto para poder probar el 429 con pocas peticiones.
 * El secreto JWT llega por la variable de entorno JWT_SECRET que define el pom para surefire y failsafe.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "crediya.simulacion.limite-por-minuto=3")
@Import(TestcontainersConfiguration.class)
abstract class IntegracionBase {
}
