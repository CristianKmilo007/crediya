package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Flujo HTTP completo de cartera con infraestructura real: el crédito nace de un evento {@code solicitud.aprobada} y
 * luego se consulta y se paga por la API, con JWT firmados de verdad. Verifica el pago, la idempotencia con Redis,
 * el orden de las cuotas, el aislamiento entre clientes y la paginación por cursor.
 */
class PagoHttpIT extends IntegracionBase {

    @Autowired
    StringRedisTemplate redis;

    @Test
    @DisplayName("pagar la cuota 1: 200, baja el saldo, publica pago.aplicado; la misma llave responde 409 PAGO_DUPLICADO")
    void pagoYPagoDuplicado() throws Exception {
        Queue cola = colaEnlazada("it.pago", "pago.aplicado");
        String cliente = clienteUnico("PAGO");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String llave = "llave-" + UUID.randomUUID();

        Respuesta pago = pagar(creditoId, 1, token, llave);

        assertThat(pago.estado()).as(pago.texto()).isEqualTo(200);
        assertThat(pago.json().get("creditoId").asString()).isEqualTo(creditoId.toString());
        assertThat(pago.json().get("numeroCuota").asInt()).isEqualTo(1);
        assertThat(pago.json().get("estadoCredito").asString()).isEqualTo("VIGENTE");
        assertThat(pago.json().get("valor").decimalValue()).isEqualByComparingTo("936496.68");
        // El saldo baja solo por el capital de la cuota (no por el valor completo): 10.000.000 - capital 1.
        BigDecimal saldo = pago.json().get("saldoPendiente").decimalValue();
        assertThat(saldo).isLessThan(new BigDecimal("10000000.00")).isGreaterThan(new BigDecimal("9000000.00"));
        // Dinero con dos decimales exactos en el texto crudo.
        assertThat(pago.texto()).contains("\"valor\":936496.68");
        assertThat(pago.texto()).containsPattern("\"saldoPendiente\":\\d+\\.\\d{2}[,}]");

        Message evento = esperarMensaje(cola.getName(), creditoId.toString());
        JsonNode datos = leer(evento).get("datos");
        assertThat(leer(evento).get("tipo").asString()).isEqualTo("pago.aplicado");
        assertThat(datos.get("clienteId").asString()).isEqualTo(cliente);
        assertThat(datos.get("numeroCuota").asInt()).isEqualTo(1);
        assertThat(datos.get("saldoPendiente").decimalValue()).isEqualByComparingTo(saldo);

        // Misma llave otra vez: Redis ya la tiene reservada.
        Respuesta repetido = pagar(creditoId, 2, token, llave);
        assertCodigo(repetido, 409, "PAGO_DUPLICADO");
        // Y la cuota 2 no se pagó.
        Respuesta detalle = enviar("GET", "/api/creditos/" + creditoId, token, null);
        assertThat(detalle.json().get("cuotas").get(1).get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(detalle.json().get("cuotas").get(0).get("estado").asString()).isEqualTo("PAGADA");
        assertThat(detalle.json().get("cuotas").get(0).get("pagadaEn").isNull()).isFalse();
    }

    @Test
    @DisplayName("la llave es por cliente: dos clientes con la misma llave pagan; el mismo cliente repetida da 409 PAGO_DUPLICADO")
    void mismaLlaveDeDosClientes() throws Exception {
        String clienteA = clienteUnico("LA");
        String clienteB = clienteUnico("LB");
        UUID creditoA = crearCredito(clienteA);
        UUID creditoB = crearCredito(clienteB);
        String llave = "pago-1";

        assertThat(pagar(creditoA, 1, tokenCliente(clienteA), llave).estado()).isEqualTo(200);
        // Antes de la corrección, este pago de otro cliente respondía un 409 falso (y delataba que la llave existía).
        Respuesta delOtro = pagar(creditoB, 1, tokenCliente(clienteB), llave);
        assertThat(delOtro.estado()).as(delOtro.texto()).isEqualTo(200);
        // El mismo cliente que repite su llave sí es un duplicado.
        assertCodigo(pagar(creditoA, 2, tokenCliente(clienteA), llave), 409, "PAGO_DUPLICADO");
        assertCodigo(pagar(creditoB, 2, tokenCliente(clienteB), llave), 409, "PAGO_DUPLICADO");
    }

    @Test
    @DisplayName("Redis: la llave se llama idem:pago:<clienteId>:<llave> y caduca como máximo a las 24 horas")
    void nombreYVigenciaDeLaLlave() throws Exception {
        String cliente = clienteUnico("TTL");
        UUID creditoId = crearCredito(cliente);
        String llave = "llave-" + UUID.randomUUID();

        assertThat(pagar(creditoId, 1, tokenCliente(cliente), llave).estado()).isEqualTo(200);

        String clave = "idem:pago:" + cliente + ":" + llave;
        assertThat(redis.hasKey(clave)).isTrue();
        // No existe la clave global antigua (solo con la llave), que permitía chocar entre clientes.
        assertThat(redis.hasKey("idem:pago:" + llave)).isFalse();
        Long segundos = redis.getExpire(clave, TimeUnit.SECONDS);
        assertThat(segundos).isNotNull().isPositive().isLessThanOrEqualTo(24L * 3600);
    }

    @Test
    @DisplayName("una llave liberada tras un fallo de negocio permite reintentar: cuota 3 antes de la 2 da 422 y luego se paga en orden")
    void cuotaFueraDeOrdenLiberaLaLlave() throws Exception {
        String cliente = clienteUnico("ORDEN");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        String llave = "llave-" + UUID.randomUUID();

        assertCodigo(pagar(creditoId, 3, token, llave), 422, "CUOTA_FUERA_DE_ORDEN");
        // El fallo liberó la llave: no queda bloqueada 24 horas por un intento que no hizo nada.
        assertThat(pagar(creditoId, 1, token, llave).estado()).isEqualTo(200);
        assertCodigo(pagar(creditoId, 1, token, "otra-" + UUID.randomUUID()), 409, "CUOTA_YA_PAGADA");
        assertCodigo(pagar(creditoId, 99, token, "otra-" + UUID.randomUUID()), 404, "CUOTA_NO_ENCONTRADA");
    }

    @Test
    @DisplayName("pagar las 12 cuotas deja el crédito PAGADO con saldo 0.00; después, 409 ESTADO_INVALIDO")
    void pagoCompleto() throws Exception {
        String cliente = clienteUnico("FIN");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);

        Respuesta ultimo = null;
        for (int numero = 1; numero <= 12; numero++) {
            ultimo = pagar(creditoId, numero, token, "k-" + UUID.randomUUID());
            assertThat(ultimo.estado()).as("cuota " + numero + ": " + ultimo.texto()).isEqualTo(200);
        }

        assertThat(ultimo.json().get("estadoCredito").asString()).isEqualTo("PAGADO");
        assertThat(ultimo.texto()).contains("\"saldoPendiente\":0.00");
        assertCodigo(pagar(creditoId, 12, token, "k-" + UUID.randomUUID()), 409, "ESTADO_INVALIDO");
        Respuesta lista = enviar("GET", "/api/creditos", token, null);
        assertThat(lista.json().get(0).get("estado").asString()).isEqualTo("PAGADO");
        assertThat(lista.json().get(0).get("proximaCuota").isNull()).isTrue();
        assertThat(lista.json().get(0).get("cuotasPagadas").asInt()).isEqualTo(12);
    }

    @Test
    @DisplayName("un cliente no ve ni paga los créditos de otro: 404 CREDITO_NO_ENCONTRADO")
    void aislamientoEntreClientes() throws Exception {
        String dueno = clienteUnico("DUENO");
        UUID creditoId = crearCredito(dueno);
        String otro = tokenCliente(clienteUnico("OTRO"));

        assertCodigo(enviar("GET", "/api/creditos/" + creditoId, otro, null), 404, "CREDITO_NO_ENCONTRADO");
        assertCodigo(enviar("GET", "/api/creditos/" + creditoId + "/movimientos", otro, null), 404,
                "CREDITO_NO_ENCONTRADO");
        assertCodigo(pagar(creditoId, 1, otro, "k-" + UUID.randomUUID()), 404, "CREDITO_NO_ENCONTRADO");
        assertThat(enviar("GET", "/api/creditos", otro, null).json().size()).isZero();
        assertThat(enviar("GET", "/api/creditos", tokenCliente(dueno), null).json().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("seguridad: sin token 401, token de analista 403, Idempotency-Key ausente 400")
    void seguridadYValidacion() throws Exception {
        String cliente = clienteUnico("SEG");
        UUID creditoId = crearCredito(cliente);

        assertCodigo(enviar("GET", "/api/creditos", null, null), 401, "NO_AUTENTICADO");
        assertCodigo(enviar("GET", "/api/creditos", new TokensDePrueba(jwt.secret()).analista(), null), 403,
                "ACCESO_DENEGADO");
        assertCodigo(pagar(creditoId, 1, tokenCliente(cliente), null), 400, "DATOS_INVALIDOS");
        assertCodigo(enviar("GET", "/api/creditos/" + creditoId + "/movimientos?limite=0", tokenCliente(cliente), null),
                400, "DATOS_INVALIDOS");
    }

    @Test
    @DisplayName("paginación por cursor (keyset): páginas estables, sin repetidos ni faltantes, del más reciente al más antiguo")
    void paginacionPorCursor() throws Exception {
        String cliente = clienteUnico("PAG");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);
        // 5 pagos + 1 desembolso = 6 movimientos.
        for (int numero = 1; numero <= 5; numero++) {
            assertThat(pagar(creditoId, numero, token, "k-" + UUID.randomUUID()).estado()).isEqualTo(200);
        }

        List<String> ids = new ArrayList<>();
        List<Instant> instantes = new ArrayList<>();
        String cursor = null;
        int paginas = 0;
        do {
            String ruta = "/api/creditos/" + creditoId + "/movimientos?limite=2" + (cursor == null ? "" : "&antesDe=" + cursor);
            Respuesta pagina = enviar("GET", ruta, token, null);
            assertThat(pagina.estado()).as(pagina.texto()).isEqualTo(200);
            for (JsonNode item : pagina.json().get("items")) {
                ids.add(item.get("id").asString());
                instantes.add(Instant.parse(item.get("ocurridoEn").asString()));
            }
            JsonNode siguiente = pagina.json().get("siguienteCursor");
            cursor = siguiente == null || siguiente.isNull() ? null : siguiente.asString();
            paginas++;
        } while (cursor != null && paginas < 10);

        assertThat(paginas).isEqualTo(3);
        assertThat(ids).hasSize(6).doesNotHaveDuplicates();
        // Orden descendente por instante.
        for (int i = 1; i < instantes.size(); i++) {
            assertThat(instantes.get(i)).isBeforeOrEqualTo(instantes.get(i - 1));
        }
        // El último elemento es el desembolso, el más antiguo.
        Respuesta primera = enviar("GET", "/api/creditos/" + creditoId + "/movimientos?limite=100", token, null);
        assertThat(primera.json().get("items").size()).isEqualTo(6);
        assertThat(primera.json().get("siguienteCursor").isNull()).isTrue();
        assertThat(primera.json().get("items").get(5).get("tipo").asString()).isEqualTo("DESEMBOLSO");
        assertThat(primera.json().get("items").get(0).get("tipo").asString()).isEqualTo("PAGO");
        assertThat(primera.json().get("items").get(5).get("numeroCuota").isNull()).isTrue();
        // La misma consulta repetida da el mismo resultado (estable).
        Respuesta repetida = enviar("GET", "/api/creditos/" + creditoId + "/movimientos?limite=100", token, null);
        assertThat(repetida.texto()).isEqualTo(primera.texto());
    }

    @Test
    @DisplayName("modo simulada (por defecto): el pago en línea responde 409 PAGO_EN_LINEA_DESHABILITADO y la pasarela activa es simulada")
    void pagoEnLineaDeshabilitadoPorDefecto() throws Exception {
        String cliente = clienteUnico("SIMU");
        UUID creditoId = crearCredito(cliente);
        String token = tokenCliente(cliente);

        assertCodigo(enviar("POST", "/api/creditos/" + creditoId + "/cuotas/1/pago-en-linea", token, null), 409,
                "PAGO_EN_LINEA_DESHABILITADO");
        assertCodigo(enviar("POST", "/api/creditos/pagos/intentos/" + UUID.randomUUID() + "/confirmacion", token, null),
                409, "PAGO_EN_LINEA_DESHABILITADO");
        Respuesta pasarela = enviar("GET", "/api/creditos/pagos/pasarela", token, null);
        assertThat(pasarela.estado()).as(pasarela.texto()).isEqualTo(200);
        assertThat(pasarela.json().get("pasarela").asString()).isEqualTo("simulada");
        // El pago simulado sigue funcionando.
        assertThat(pagar(creditoId, 1, token, "llave-" + UUID.randomUUID()).estado()).isEqualTo(200);
    }
}
