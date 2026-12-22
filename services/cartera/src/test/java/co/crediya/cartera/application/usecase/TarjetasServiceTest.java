package co.crediya.cartera.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.out.ClientePasarelaRepositoryPort;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.application.port.out.TarjetasPasarelaPort;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CrediYaException;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.Tarjeta;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pruebas de los casos de uso de tarjetas con dobles de Mockito: crear o reutilizar el cliente de la pasarela, tarjeta
 * repetida, cliente que solo conoce la pasarela, 404 al borrar sin cliente, y el caso de uso deshabilitado.
 */
@ExtendWith(MockitoExtension.class)
class TarjetasServiceTest {

    private static final Instant AHORA = Instant.parse("2026-12-21T10:00:00Z");
    private static final Clock RELOJ = Clock.fixed(AHORA, ZoneOffset.UTC);
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Tarjeta TARJETA = new Tarjeta("k9x2abc", "visa", "1111", null, null, null, null, null);

    @Mock
    ClientePasarelaRepositoryPort clientes;
    @Mock
    TarjetasPasarelaPort pasarela;

    @BeforeEach
    void preparar() {
        org.mockito.Mockito.lenient().when(pasarela.nombre()).thenReturn("openpay");
    }

    @Test
    @DisplayName("guardar: la primera vez crea el cliente en la pasarela, lo registra y guarda la tarjeta con su id")
    void guardaCreandoElCliente() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.crearOBuscarCliente(CLIENTE, "Ana Pérez")).thenReturn("cust1");
        when(clientes.registrar(CLIENTE, "openpay", "cust1", AHORA)).thenReturn("cust1");
        when(pasarela.guardarTarjeta("cust1", "tok", "ses")).thenReturn(TARJETA);

        Tarjeta guardada = new GuardarTarjetaService(clientes, pasarela, RELOJ)
                .guardar(CLIENTE, "Ana Pérez", "tok", "ses");

        assertThat(guardada).isEqualTo(TARJETA);
        verify(clientes).registrar(CLIENTE, "openpay", "cust1", AHORA);
    }

    @Test
    @DisplayName("guardar: si otra petición registró al cliente primero, se usa el que quedó guardado")
    void guardaConElClienteQueGano() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.crearOBuscarCliente(CLIENTE, null)).thenReturn("cust1");
        when(clientes.registrar(CLIENTE, "openpay", "cust1", AHORA)).thenReturn("custGanador");
        when(pasarela.guardarTarjeta("custGanador", "tok", "ses")).thenReturn(TARJETA);

        assertThat(new GuardarTarjetaService(clientes, pasarela, RELOJ).guardar(CLIENTE, null, "tok", "ses"))
                .isEqualTo(TARJETA);
    }

    @Test
    @DisplayName("guardar: con el cliente ya registrado no se vuelve a crear nada en la pasarela")
    void guardaReutilizandoElCliente() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));
        when(pasarela.guardarTarjeta("cust1", "tok", "ses")).thenReturn(TARJETA);

        new GuardarTarjetaService(clientes, pasarela, RELOJ).guardar(CLIENTE, "Ana Pérez", "tok", "ses");

        verify(pasarela, never()).crearOBuscarCliente(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(clientes, never()).registrar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("guardar: si la pasarela falla al guardar la tarjeta, el cliente ya registrado se conserva y el error se propaga")
    void guardaConFalloDeLaPasarela() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.crearOBuscarCliente(CLIENTE, "Ana")).thenReturn("cust1");
        when(clientes.registrar(CLIENTE, "openpay", "cust1", AHORA)).thenReturn("cust1");
        when(pasarela.guardarTarjeta("cust1", "tok", "ses")).thenThrow(new PasarelaNoDisponibleException());

        assertThatThrownBy(() -> new GuardarTarjetaService(clientes, pasarela, RELOJ)
                .guardar(CLIENTE, "Ana", "tok", "ses")).isInstanceOf(PasarelaNoDisponibleException.class);
        verify(clientes).registrar(CLIENTE, "openpay", "cust1", AHORA);
    }

    private static List<Tarjeta> tarjetas(int cantidad) {
        return java.util.stream.IntStream.range(0, cantidad)
                .mapToObj(i -> new Tarjeta("t" + i, "visa", "000" + i, null, null, null, null, null)).toList();
    }

    @Test
    @DisplayName("guardar: con 10 tarjetas ya guardadas responde 409 TARJETAS_LIMITE y no guarda nada")
    void guardarConElLimite() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));
        when(pasarela.listarTarjetas("cust1")).thenReturn(tarjetas(10));

        assertThatThrownBy(() -> new GuardarTarjetaService(clientes, pasarela, RELOJ)
                .guardar(CLIENTE, "Ana", "tok", "ses"))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .hasMessage("Ya tiene 10 tarjetas guardadas. Borre una para guardar otra.")
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETAS_LIMITE);

        verify(pasarela, never()).guardarTarjeta(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("guardar: con 9 tarjetas guardadas todavía se guarda la décima")
    void guardarConNueveTarjetas() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));
        when(pasarela.listarTarjetas("cust1")).thenReturn(tarjetas(9));
        when(pasarela.guardarTarjeta("cust1", "tok", "ses")).thenReturn(TARJETA);

        assertThat(new GuardarTarjetaService(clientes, pasarela, RELOJ).guardar(CLIENTE, "Ana", "tok", "ses"))
                .isEqualTo(TARJETA);
    }

    @Test
    @DisplayName("guardar: la misma tarjeta guardada desde otra instalación responde 409 y se borra solo la nueva")
    void guardarUnaTarjetaRepetida() {
        // Esta base no conoce al cliente, pero la pasarela sí: guardó la tarjeta desde otra instalación.
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.crearOBuscarCliente(CLIENTE, "Ana")).thenReturn("cust1");
        when(clientes.registrar(CLIENTE, "openpay", "cust1", AHORA)).thenReturn("cust1");
        when(pasarela.listarTarjetas("cust1"))
                .thenReturn(List.of(new Tarjeta("vieja", "visa", "1111", "ANA PEREZ", "12", "29", "Banco", "credit")));
        when(pasarela.guardarTarjeta("cust1", "tok", "ses"))
                .thenReturn(new Tarjeta("nueva", "visa", "1111", "Ana Pérez", "12", "29", null, null));

        assertThatThrownBy(() -> new GuardarTarjetaService(clientes, pasarela, RELOJ)
                .guardar(CLIENTE, "Ana", "tok", "ses"))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .hasMessage("Esta tarjeta ya está guardada.")
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETA_YA_GUARDADA);

        verify(pasarela).eliminarTarjeta("cust1", "nueva");
        verify(pasarela, never()).eliminarTarjeta("cust1", "vieja");
    }

    @ParameterizedTest(name = "{0} {1} {2}/{3} con id {4}")
    @CsvSource({
            "mastercard, 1111, 12, 29, nueva",
            "visa,       2222, 12, 29, nueva",
            "visa,       1111, 11, 29, nueva",
            "visa,       1111, 12, 30, nueva",
            "visa,           , 12, 29, nueva",
            // La pasarela devolvió el registro que ya existía: borrarlo dejaría al cliente sin su tarjeta.
            "visa,       1111, 12, 29, vieja"})
    @DisplayName("guardar: otra marca, terminación o vencimiento es otra tarjeta, y nunca se borra la que ya estaba")
    void guardarUnaTarjetaDistinta(String marca, String terminacion, String mes, String anio, String id) {
        Tarjeta nueva = new Tarjeta(id, marca, terminacion, null, mes, anio, null, null);
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));
        when(pasarela.listarTarjetas("cust1"))
                .thenReturn(List.of(new Tarjeta("vieja", "visa", "1111", null, "12", "29", null, null)));
        when(pasarela.guardarTarjeta("cust1", "tok", "ses")).thenReturn(nueva);

        assertThat(new GuardarTarjetaService(clientes, pasarela, RELOJ).guardar(CLIENTE, "Ana", "tok", "ses"))
                .isEqualTo(nueva);

        verify(pasarela, never()).eliminarTarjeta(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("listar: con el cliente registrado se piden las tarjetas a la pasarela, sin buscarlo allí")
    void lista() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));
        when(pasarela.listarTarjetas("cust1")).thenReturn(List.of(TARJETA));

        assertThat(new ListarTarjetasService(clientes, pasarela, RELOJ).listar(CLIENTE)).containsExactly(TARJETA);

        verify(pasarela, never()).buscarCliente(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("listar: si esta base no conoce al cliente pero la pasarela sí, lo registra y muestra sus tarjetas")
    void listaUnClienteQueSoloConoceLaPasarela() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.buscarCliente(CLIENTE)).thenReturn(Optional.of("cust1"));
        when(clientes.registrar(CLIENTE, "openpay", "cust1", AHORA)).thenReturn("cust1");
        when(pasarela.listarTarjetas("cust1")).thenReturn(List.of(TARJETA));

        assertThat(new ListarTarjetasService(clientes, pasarela, RELOJ).listar(CLIENTE)).containsExactly(TARJETA);
    }

    @Test
    @DisplayName("listar: un cliente que la pasarela tampoco conoce recibe una lista vacía; no se crea ni se registra")
    void listaVaciaSinCliente() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());
        when(pasarela.buscarCliente(CLIENTE)).thenReturn(Optional.empty());

        assertThat(new ListarTarjetasService(clientes, pasarela, RELOJ).listar(CLIENTE)).isEmpty();

        verify(pasarela, never()).listarTarjetas(org.mockito.ArgumentMatchers.any());
        verify(pasarela, never()).crearOBuscarCliente(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(clientes, never()).registrar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("borrar: pasa siempre por el cliente propio en la pasarela")
    void borra() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.of("cust1"));

        new EliminarTarjetaService(clientes, pasarela, RELOJ).eliminar(CLIENTE, "k9x2abc");

        verify(pasarela).eliminarTarjeta("cust1", "k9x2abc");
    }

    @Test
    @DisplayName("borrar: sin cliente en la pasarela responde 404 TARJETA_NO_ENCONTRADA y no llama a la pasarela")
    void borraSinCliente() {
        when(clientes.buscar(CLIENTE, "openpay")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new EliminarTarjetaService(clientes, pasarela, RELOJ).eliminar(CLIENTE, "k9x2abc"))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETA_NO_ENCONTRADA);
        verify(pasarela, never()).eliminarTarjeta(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("deshabilitado: los tres casos de uso responden 409 TARJETAS_NO_DISPONIBLES con el mensaje del ambiente")
    void deshabilitado() {
        for (Runnable llamada : List.<Runnable>of(
                () -> TarjetasDeshabilitadoService.guardar().guardar(CLIENTE, "Ana", "tok", "ses"),
                () -> TarjetasDeshabilitadoService.listar().listar(CLIENTE),
                () -> TarjetasDeshabilitadoService.eliminar().eliminar(CLIENTE, "k9x2abc"))) {
            assertThatThrownBy(llamada::run)
                    .isInstanceOf(ConflictoDeEstadoException.class)
                    .hasMessage("Guardar tarjetas no está disponible en este ambiente.")
                    .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.TARJETAS_NO_DISPONIBLES);
        }
        verifyNoInteractions(clientes, pasarela);
    }
}
