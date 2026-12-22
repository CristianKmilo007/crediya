package co.crediya.cartera.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.crediya.cartera.IntegracionBase;
import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.domain.ClienteId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Integración del adaptador de clientes de la pasarela con PostgreSQL real: la migración V6 se aplica, ida y vuelta del
 * identificador, la clave primaria decide quién gana cuando dos primeras peticiones compiten, y una cuenta de la pasarela
 * no puede pertenecer a dos clientes.
 */
class ClientePasarelaRepositoryAdapterIT extends IntegracionBase {

    private static final Instant T0 = Instant.parse("2026-12-21T10:00:00Z");

    @Autowired
    ClientePasarelaRepositoryPort repositorio;

    private static String unico(String prefijo) {
        return prefijo + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    @DisplayName("la migración V6 creó la tabla con su clave primaria (cliente, pasarela) y la unicidad (pasarela, cuenta)")
    void laMigracionSeAplico() {
        List<String> restricciones = jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.table_constraints WHERE table_name = 'clientes_pasarela'",
                String.class);

        assertThat(restricciones).contains("pk_clientes_pasarela", "uq_clientes_pasarela_cuenta");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '6' AND success",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("buscar sin registro está vacío; después de registrar devuelve el identificador y guarda la fecha")
    void registraYBusca() {
        ClienteId cliente = new ClienteId(unico("CLI"));
        assertThat(repositorio.buscar(cliente, "openpay")).isEmpty();

        assertThat(repositorio.registrar(cliente, "openpay", unico("cust"), T0)).startsWith("cust");

        assertThat(repositorio.buscar(cliente, "openpay")).isPresent().get().asString().startsWith("cust");
        assertThat(repositorio.buscar(cliente, "otra")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT creado_en FROM clientes_pasarela WHERE cliente_id = ?",
                java.sql.Timestamp.class, cliente.valor()).toInstant()).isEqualTo(T0);
    }

    @Test
    @DisplayName("registrar dos veces al mismo cliente deja el primero y devuelve el que ganó")
    void elPrimeroGana() {
        ClienteId cliente = new ClienteId(unico("CLI"));
        String primero = unico("cust");

        assertThat(repositorio.registrar(cliente, "openpay", primero, T0)).isEqualTo(primero);
        assertThat(repositorio.registrar(cliente, "openpay", unico("cust"), T0.plusSeconds(5))).isEqualTo(primero);

        assertThat(repositorio.buscar(cliente, "openpay")).contains(primero);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clientes_pasarela WHERE cliente_id = ?", Integer.class,
                cliente.valor())).isEqualTo(1);
    }

    @Test
    @DisplayName("dos primeras peticiones simultáneas del mismo cliente terminan con el mismo identificador y una sola fila")
    void competenciaEntrePeticiones() throws Exception {
        ClienteId cliente = new ClienteId(unico("CLI"));
        String cuenta = unico("cust");
        int hilos = 8;
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<String>> resultados = new java.util.ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                Callable<String> tarea = () -> {
                    salida.await();
                    return repositorio.registrar(cliente, "openpay", cuenta, T0);
                };
                resultados.add(pool.submit(tarea));
            }
            salida.countDown();
            for (Future<String> resultado : resultados) {
                assertThat(resultado.get()).isEqualTo(cuenta);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clientes_pasarela WHERE cliente_id = ?", Integer.class,
                cliente.valor())).isEqualTo(1);
    }

    @Test
    @DisplayName("una cuenta de la pasarela que ya es de otro cliente no se puede registrar: la violación se propaga")
    void unaCuentaNoPerteneceADosClientes() {
        String cuenta = unico("cust");
        repositorio.registrar(new ClienteId(unico("CLI")), "openpay", cuenta, T0);

        assertThatThrownBy(() -> repositorio.registrar(new ClienteId(unico("CLI")), "openpay", cuenta, T0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
