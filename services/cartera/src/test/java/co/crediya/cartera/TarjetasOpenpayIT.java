package co.crediya.cartera;

import static org.assertj.core.api.Assertions.assertThat;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.Tarjeta;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * Tarjetas con {@code openpay} y la llave pública configurada, de punta a punta y sin llamar jamás a Openpay: las llaves
 * son falsas (solo pasan la validación de arranque) y el adaptador real se reemplaza por una pasarela de tarjetas falsa
 * {@code @Primary}, que guarda las tarjetas por cliente de la pasarela, como Openpay.
 *
 * <p>Comprueba el cliente de la pasarela por cliente de CrediYa (se crea una vez y se guarda en la base), que cada cliente
 * solo ve y borra sus propias tarjetas, y que el endpoint de la pasarela entrega la llave pública y nunca la privada.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
                "crediya.pagos.pasarela=openpay",
                "crediya.pagos.openpay.merchant-id=mprueba",
                "crediya.pagos.openpay.private-key=sk_privada_de_prueba",
                "crediya.pagos.openpay.llave-publica=pk_publica_de_prueba",
                "crediya.pagos.reconciliacion.habilitada=false"})
@Import(TarjetasOpenpayIT.TarjetasFalsasConfiguracion.class)
class TarjetasOpenpayIT extends IntegracionBase {

    /** La pasarela falsa usa los últimos 4 caracteres del token como terminación de la tarjeta. */
    private static final String CUERPO = "{\"tokenId\":\"kqh8abc1111\",\"deviceSessionId\":\"sesion_ABC-123\"}";
    private static final String OTRA_TARJETA = CUERPO.replace("1111", "2222");

    /** Pasarela falsa: recuerda a los clientes, guarda sus tarjetas (acepta repetidas) y puede fallar la próxima vez. */
    static final class TarjetasFalsas implements TarjetasPasarelaPort {
        final AtomicInteger clientesCreados = new AtomicInteger();
        final AtomicInteger tarjetasCreadas = new AtomicInteger();
        final AtomicInteger listados = new AtomicInteger();
        final Map<String, String> clientes = new ConcurrentHashMap<>();
        final Map<String, List<Tarjeta>> tarjetas = new ConcurrentHashMap<>();
        volatile boolean fallar;

        @Override
        public String nombre() {
            return "falsa";
        }

        @Override
        public String crearOBuscarCliente(ClienteId clienteId, String nombreCliente) {
            return clientes.computeIfAbsent(clienteId.valor(), k -> "cust" + clientesCreados.incrementAndGet());
        }

        @Override
        public java.util.Optional<String> buscarCliente(ClienteId clienteId) {
            return java.util.Optional.ofNullable(clientes.get(clienteId.valor()));
        }

        @Override
        public Tarjeta guardarTarjeta(String clientePasarelaId, String tokenId, String deviceSessionId) {
            if (fallar) {
                throw new PasarelaNoDisponibleException();
            }
            Tarjeta tarjeta = new Tarjeta("tar" + tarjetasCreadas.incrementAndGet() + "x",
                    "visa", tokenId.substring(tokenId.length() - 4), "ANA PEREZ", "12", "29", "Banco de Prueba",
                    "credit");
            tarjetas.computeIfAbsent(clientePasarelaId, k -> new ArrayList<>()).add(tarjeta);
            return tarjeta;
        }

        @Override
        public List<Tarjeta> listarTarjetas(String clientePasarelaId) {
            listados.incrementAndGet();
            return List.copyOf(tarjetas.getOrDefault(clientePasarelaId, List.of()));
        }

        @Override
        public void eliminarTarjeta(String clientePasarelaId, String tarjetaId) {
            List<Tarjeta> propias = tarjetas.getOrDefault(clientePasarelaId, new ArrayList<>());
            if (!propias.removeIf(t -> t.id().equals(tarjetaId))) {
                throw new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA, "No se encontró la tarjeta.");
            }
        }

        @Override
        public java.util.Optional<Tarjeta> buscarTarjeta(String clientePasarelaId, String tarjetaId) {
            return tarjetas.getOrDefault(clientePasarelaId, List.of()).stream()
                    .filter(t -> t.id().equals(tarjetaId)).findFirst();
        }

        @Override
        public ResultadoCobroConTarjeta cobrarConTarjeta(String clientePasarelaId,
                                                         SolicitudCobroConTarjeta solicitud) {
            // Esta prueba no cobra: el cobro con tarjeta se prueba en PagoConTarjetaOpenpayIT.
            throw new UnsupportedOperationException();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TarjetasFalsasConfiguracion {
        @Bean
        @Primary
        TarjetasFalsas tarjetasFalsas() {
            return new TarjetasFalsas();
        }
    }

    @Autowired
    TarjetasFalsas falsas;

    private int filasDelCliente(String clienteId) {
        return jdbc.queryForObject("SELECT count(*) FROM clientes_pasarela WHERE cliente_id = ?", Integer.class,
                clienteId);
    }

    @Test
    @DisplayName("la pasarela entrega merchantId, llave pública y sandbox, y nunca la llave privada")
    void entregaLosDatosPublicos() throws Exception {
        Respuesta pasarela = enviar("GET", "/api/creditos/pagos/pasarela", tokenCliente(clienteUnico("TAROP")), null);

        assertThat(pasarela.estado()).as(pasarela.texto()).isEqualTo(200);
        assertThat(pasarela.json().get("pasarela").asString()).isEqualTo("openpay");
        assertThat(pasarela.json().get("tarjetas").get("merchantId").asString()).isEqualTo("mprueba");
        assertThat(pasarela.json().get("tarjetas").get("llavePublica").asString()).isEqualTo("pk_publica_de_prueba");
        // La URL por defecto es la del sandbox.
        assertThat(pasarela.json().get("tarjetas").get("sandbox").asBoolean()).isTrue();
        assertThat(pasarela.texto()).doesNotContain("sk_");
    }

    @Test
    @DisplayName("guardar crea el cliente de la pasarela una sola vez, lo guarda en la base y lista y borra solo las tarjetas propias")
    void ciclo() throws Exception {
        String ana = clienteUnico("TAROP");
        String beto = clienteUnico("TAROP");
        String tokenAna = tokenCliente(ana);
        String tokenBeto = tokenCliente(beto);

        // Antes de guardar: lista vacía, sin crear ni registrar al cliente, y borrar responde 404.
        int listadosAntes = falsas.listados.get();
        Respuesta vacia = enviar("GET", "/api/creditos/tarjetas", tokenAna, null);
        assertThat(vacia.estado()).isEqualTo(200);
        assertThat(vacia.json().size()).isZero();
        assertThat(falsas.listados.get()).isEqualTo(listadosAntes);
        assertCodigo(enviar("DELETE", "/api/creditos/tarjetas/tar1x", tokenAna, null), 404, "TARJETA_NO_ENCONTRADA");
        assertThat(filasDelCliente(ana)).isZero();

        // Guardar: 201 con la tarjeta, y el cliente queda registrado.
        Respuesta guardada = enviarJson("POST", "/api/creditos/tarjetas", tokenAna, CUERPO);
        assertThat(guardada.estado()).as(guardada.texto()).isEqualTo(201);
        assertThat(guardada.json().get("marca").asString()).isEqualTo("visa");
        assertThat(guardada.json().get("terminacion").asString()).isEqualTo("1111");
        String tarjetaDeAna = guardada.json().get("id").asString();
        assertThat(filasDelCliente(ana)).isEqualTo(1);
        int clientesTrasLaPrimera = falsas.clientesCreados.get();

        // La misma tarjeta otra vez: 409, y sigue habiendo una sola.
        assertCodigo(enviarJson("POST", "/api/creditos/tarjetas", tokenAna, CUERPO), 409, "TARJETA_YA_GUARDADA");
        assertThat(enviar("GET", "/api/creditos/tarjetas", tokenAna, null).json().size()).isEqualTo(1);

        // Una segunda tarjeta reutiliza al cliente: no se crea otro.
        assertThat(enviarJson("POST", "/api/creditos/tarjetas", tokenAna, OTRA_TARJETA).estado()).isEqualTo(201);
        assertThat(falsas.clientesCreados.get()).isEqualTo(clientesTrasLaPrimera);
        assertThat(filasDelCliente(ana)).isEqualTo(1);
        assertThat(enviar("GET", "/api/creditos/tarjetas", tokenAna, null).json().size()).isEqualTo(2);

        // Otro cliente no ve ni puede borrar las tarjetas de Ana.
        assertThat(enviar("GET", "/api/creditos/tarjetas", tokenBeto, null).json().size()).isZero();
        enviarJson("POST", "/api/creditos/tarjetas", tokenBeto, CUERPO);
        assertCodigo(enviar("DELETE", "/api/creditos/tarjetas/" + tarjetaDeAna, tokenBeto, null), 404,
                "TARJETA_NO_ENCONTRADA");
        assertThat(enviar("GET", "/api/creditos/tarjetas", tokenAna, null).json().size()).isEqualTo(2);

        // Ana sí puede borrar la suya.
        assertThat(enviar("DELETE", "/api/creditos/tarjetas/" + tarjetaDeAna, tokenAna, null).estado())
                .isEqualTo(204);
        assertThat(enviar("GET", "/api/creditos/tarjetas", tokenAna, null).json().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("una tarjeta guardada desde otra instalación aparece desde el principio y no se puede repetir")
    void tarjetaDeOtraInstalacion() throws Exception {
        String cliente = clienteUnico("TAROP");
        String token = tokenCliente(cliente);
        // La pasarela ya tiene al cliente y su tarjeta, pero esta base de datos no lo conoce.
        falsas.guardarTarjeta(falsas.crearOBuscarCliente(new ClienteId(cliente), "Ana"), "kqh8abc1111", "sesion");
        assertThat(filasDelCliente(cliente)).isZero();

        assertThat(enviar("GET", "/api/creditos/tarjetas", token, null).json().size()).isEqualTo(1);
        assertThat(filasDelCliente(cliente)).isEqualTo(1);

        assertCodigo(enviarJson("POST", "/api/creditos/tarjetas", token, CUERPO), 409, "TARJETA_YA_GUARDADA");
        assertThat(enviar("GET", "/api/creditos/tarjetas", token, null).json().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("si la pasarela falla al guardar responde 503 y el cliente ya registrado se reutiliza en el siguiente intento")
    void pasarelaNoDisponible() throws Exception {
        String cliente = clienteUnico("TAROP");
        String token = tokenCliente(cliente);

        falsas.fallar = true;
        try {
            assertCodigo(enviarJson("POST", "/api/creditos/tarjetas", token, CUERPO), 503, "PASARELA_NO_DISPONIBLE");
        } finally {
            falsas.fallar = false;
        }
        assertThat(filasDelCliente(cliente)).isEqualTo(1);
        int creados = falsas.clientesCreados.get();

        assertThat(enviarJson("POST", "/api/creditos/tarjetas", token, CUERPO).estado()).isEqualTo(201);
        assertThat(falsas.clientesCreados.get()).isEqualTo(creados);
    }
}
