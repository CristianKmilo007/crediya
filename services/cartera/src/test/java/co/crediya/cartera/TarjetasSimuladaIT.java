package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tarjetas con el modo de pago por defecto ({@code PAGOS_PASARELA=simulada}, que el pom fuerza en las pruebas): de punta
 * a punta con la seguridad real, el endpoint de la pasarela trae {@code tarjetas} nulo y los tres endpoints de tarjetas
 * responden 409 TARJETAS_NO_DISPONIBLES.
 */
class TarjetasSimuladaIT extends IntegracionBase {

    private static final String CUERPO = "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"sesion_ABC-123\"}";

    @Test
    @DisplayName("en modo simulada: tarjetas es nulo en la pasarela y las tarjetas responden 409 con el mensaje del ambiente")
    void tarjetasNoDisponibles() throws Exception {
        String token = tokenCliente(clienteUnico("TARSIM"));

        Respuesta pasarela = enviar("GET", "/api/creditos/pagos/pasarela", token, null);
        assertThat(pasarela.estado()).as(pasarela.texto()).isEqualTo(200);
        assertThat(pasarela.json().get("pasarela").asString()).isEqualTo("simulada");
        assertThat(pasarela.json().has("tarjetas")).isTrue();
        assertThat(pasarela.json().get("tarjetas").isNull()).isTrue();

        for (Respuesta respuesta : new Respuesta[] {
                enviar("GET", "/api/creditos/tarjetas", token, null),
                enviarJson("POST", "/api/creditos/tarjetas", token, CUERPO),
                enviar("DELETE", "/api/creditos/tarjetas/k9x2abc", token, null)}) {
            assertCodigo(respuesta, 409, "TARJETAS_NO_DISPONIBLES");
            assertThat(respuesta.json().get("mensaje").asString())
                    .isEqualTo("Guardar tarjetas no está disponible en este ambiente.");
        }
    }

    @Test
    @DisplayName("la validación de formato responde 400 antes que cualquier otra cosa, y sin token o con otro rol no hay acceso")
    void validacionYSeguridad() throws Exception {
        String token = tokenCliente(clienteUnico("TARSIM"));

        assertThat(enviarJson("POST", "/api/creditos/tarjetas", token, "{\"tokenId\":\"con espacio\","
                + "\"deviceSessionId\":\"s1\"}").estado()).isEqualTo(400);
        assertThat(enviarJson("POST", "/api/creditos/tarjetas", token, "{}").estado()).isEqualTo(400);
        assertThat(enviar("DELETE", "/api/creditos/tarjetas/ABC", token, null).estado()).isEqualTo(400);

        assertThat(enviar("GET", "/api/creditos/tarjetas", null, null).estado()).isEqualTo(401);
        assertThat(enviar("GET", "/api/creditos/tarjetas", new TokensDePrueba(jwt.secret()).analista(), null).estado())
                .isEqualTo(403);
    }
}
