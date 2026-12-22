package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pagar con una tarjeta guardada con el modo por defecto ({@code PAGOS_PASARELA=simulada}), de punta a punta con la
 * seguridad real: el endpoint responde 409 TARJETAS_NO_DISPONIBLES, el formato se valida antes, y la migración V7 dejó
 * la columna del método de pago de los intentos con su valor por defecto y su restricción.
 */
class PagoConTarjetaSimuladaIT extends IntegracionBase {

    private static final String CUERPO = "{\"tarjetaId\":\"k9x2abc\",\"deviceSessionId\":\"sesion_ABC-123\"}";

    private static String ruta(UUID creditoId) {
        return "/api/creditos/" + creditoId + "/cuotas/1/pago-con-tarjeta";
    }

    @Test
    @DisplayName("en modo simulada: 409 TARJETAS_NO_DISPONIBLES y la cuota queda sin pagar")
    void noDisponible() throws Exception {
        String cliente = clienteUnico("PCTSIM");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);

        Respuesta respuesta = enviarJson("POST", ruta(creditoId), token, CUERPO);

        assertCodigo(respuesta, 409, "TARJETAS_NO_DISPONIBLES");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intentos_pago WHERE credito_id = ?", Integer.class,
                creditoId)).isZero();
        Respuesta detalle = enviar("GET", "/api/creditos/" + creditoId, token, null);
        assertThat(detalle.json().get("cuotas").get(0).get("estado").asString()).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("400 por formato antes que cualquier otra cosa; 401 sin token y 403 para un analista")
    void validacionYSeguridad() throws Exception {
        String token = tokenCliente(clienteUnico("PCTSIM"));
        UUID creditoId = UUID.randomUUID();

        assertThat(enviarJson("POST", ruta(creditoId), token, "{}").estado()).isEqualTo(400);
        assertThat(enviarJson("POST", ruta(creditoId), token,
                "{\"tarjetaId\":\"K9X\",\"deviceSessionId\":\"s1\"}").estado()).isEqualTo(400);
        assertThat(enviarJson("POST", ruta(creditoId), token,
                "{\"tarjetaId\":\"k9x\",\"deviceSessionId\":\"con espacio\"}").estado()).isEqualTo(400);

        assertThat(enviarJson("POST", ruta(creditoId), null, CUERPO).estado()).isEqualTo(401);
        assertThat(enviarJson("POST", ruta(creditoId), new TokensDePrueba(jwt.secret()).analista(), CUERPO).estado())
                .isEqualTo(403);
    }

    @Test
    @DisplayName("la migración V7 agrega metodo_pago con el valor por defecto PAGINA y una restricción de valores")
    void migracionAplicada() {
        assertThat(jdbc.queryForObject("""
                SELECT column_default FROM information_schema.columns
                WHERE table_name = 'intentos_pago' AND column_name = 'metodo_pago' AND is_nullable = 'NO'
                """, String.class)).contains("PAGINA");
        assertThat(jdbc.queryForObject("""
                SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ck_intentos_pago_metodo_pago'
                """, String.class)).contains("PAGINA").contains("TARJETA_GUARDADA");
        assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '7'",
                Boolean.class)).isTrue();
    }
}
