package co.crediya.solicitudes;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.solicitudes.infrastructure.config.JwtProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Direcciones que rechaza el cortafuegos de Spring Security ({@code StrictHttpFirewall}), probadas contra el servidor
 * real (Tomcat en un puerto aleatorio).
 *
 * <p>Se necesita el servidor real porque {@code MockMvc} no reproduce el fallo: el 401 que se corrige nace de un
 * segundo despacho interno hacia {@code /error} que solo hace el contenedor. Y se usa {@code java.net.http.HttpClient}
 * con {@code URI.create} porque envía la ruta TAL CUAL, con su {@code ;}, sin normalizarla.
 *
 * <p>El contrato exige 400 {@code DATOS_INVALIDOS} con cuerpo JSON, con token o sin él, tanto bajo el prefijo del
 * servicio como fuera de él.
 */
class DireccionRechazadaHttpIT extends IntegracionBase {

    private static final String[] RUTAS = {
            "/api/solicitudes;x=1",
            "/api/solicitudes;jsessionid=abc",
            "/api/otra-ruta;x=1"
    };

    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    JwtProperties jwt;

    @Test
    @DisplayName("una dirección rechazada por el cortafuegos (;) responde 400 DATOS_INVALIDOS con y sin token, no 401")
    void direccionRechazadaPorElCortafuegos() throws Exception {
        String[] tokens = {null, TokensDePrueba.cliente(jwt.secret(), "CLI-001"), TokensDePrueba.analista(jwt.secret())};
        for (String ruta : RUTAS) {
            for (String token : tokens) {
                HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta));
                if (token != null) {
                    peticion.header("Authorization", "Bearer " + token);
                }
                HttpResponse<String> r = http.send(peticion.GET().build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

                String caso = ruta + " con token=" + (token != null);
                assertThat(r.statusCode()).as(caso + ": " + r.body()).isEqualTo(400);
                assertThat(r.headers().firstValue("Content-Type").orElse("")).as(caso).startsWith("application/json");
                JsonNode cuerpo = json.readTree(r.body());
                assertThat(cuerpo.get("codigo").asString()).as(caso).isEqualTo("DATOS_INVALIDOS");
                assertThat(cuerpo.get("mensaje").isString()).as(caso).isTrue();
                assertThat(cuerpo.get("detalles").isArray()).as(caso).isTrue();
            }
        }
    }
}
