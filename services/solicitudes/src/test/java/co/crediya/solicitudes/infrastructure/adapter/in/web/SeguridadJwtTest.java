package co.crediya.solicitudes.infrastructure.adapter.in.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.solicitudes.TokensDePrueba;
import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.ListarMisSolicitudesUseCase;
import co.crediya.solicitudes.application.port.in.ListarSolicitudesPorEstadoUseCase;
import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.infrastructure.config.ConfiguracionWebDePrueba;
import co.crediya.solicitudes.infrastructure.config.JwtProperties;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Pruebas de la validación REAL de tokens: aquí NO se usa {@code jwt()} (que se salta la validación); se firman
 * tokens de verdad y viajan en el encabezado {@code Authorization}, de modo que pasan por el decodificador, los
 * validadores y las reglas de {@code SecurityConfig}.
 *
 * <p>Regla: todo token inválido responde 401 NO_AUTENTICADO; un token válido sin permiso responde 403.
 */
@WebMvcTest(SolicitudController.class)
@Import(ConfiguracionWebDePrueba.class)
class SeguridadJwtTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtProperties propiedades;

    @MockitoBean
    RadicarSolicitudUseCase radicar;
    @MockitoBean
    ListarMisSolicitudesUseCase listarMias;
    @MockitoBean
    ListarSolicitudesPorEstadoUseCase listarPorEstado;
    @MockitoBean
    AprobarSolicitudUseCase aprobar;
    @MockitoBean
    RechazarSolicitudUseCase rechazar;

    @BeforeEach
    void preparar() {
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of());
        when(listarPorEstado.listar(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
    }

    private ResultActions pedirMisSolicitudes(String token) throws Exception {
        return mvc.perform(get("/api/solicitudes/mias").header("Authorization", "Bearer " + token));
    }

    private void esperarNoAutenticado(ResultActions resultado) throws Exception {
        resultado.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @Test
    @DisplayName("200: un token firmado con el secreto compartido, con exp, roles y clienteId, es aceptado")
    void tokenValido() throws Exception {
        pedirMisSolicitudes(TokensDePrueba.cliente(propiedades.secret(), "CLI-001")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("200: un token de ANALISTA, que no lleva clienteId, sigue siendo válido")
    void analistaSinClienteIdEsValido() throws Exception {
        mvc.perform(get("/api/solicitudes").header("Authorization",
                        "Bearer " + TokensDePrueba.analista(propiedades.secret())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("401: token vencido")
    void tokenVencido() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001",
                Instant.now().minusSeconds(3600));

        esperarNoAutenticado(pedirMisSolicitudes(token));
    }

    @Test
    @DisplayName("401: token firmado con otra clave")
    void firmadoConOtraClave() throws Exception {
        String token = TokensDePrueba.emitir("otro-secreto-distinto-de-al-menos-32-caracteres!!", "cliente1",
                List.of("CLIENTE"), "CLI-001", Instant.now().plusSeconds(3600));

        esperarNoAutenticado(pedirMisSolicitudes(token));
    }

    @Test
    @DisplayName("401: token sin firma (alg=none)")
    void tokenSinFirma() throws Exception {
        esperarNoAutenticado(pedirMisSolicitudes(TokensDePrueba.sinFirma()));
    }

    @Test
    @DisplayName("401: token sin el claim exp (no caduca nunca)")
    void tokenSinExpiracion() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001", null);

        esperarNoAutenticado(pedirMisSolicitudes(token));
    }

    @Test
    @DisplayName("401: token de CLIENTE sin clienteId, o con clienteId en blanco (antes terminaba en 500)")
    void clienteSinClienteId() throws Exception {
        for (String clienteId : new String[] {null, "  "}) {
            String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), clienteId,
                    Instant.now().plusSeconds(3600));

            esperarNoAutenticado(pedirMisSolicitudes(token));
        }
    }

    @Test
    @DisplayName("401: un clienteId de 21 caracteres supera la columna cliente_id VARCHAR(20) (antes terminaba en 500)")
    void clienteIdDemasiadoLargo() throws Exception {
        String token = TokensDePrueba.cliente(propiedades.secret(), "C".repeat(21));

        esperarNoAutenticado(pedirMisSolicitudes(token));
    }

    @Test
    @DisplayName("200: un clienteId de exactamente 20 caracteres es válido")
    void clienteIdEnElLimite() throws Exception {
        String token = TokensDePrueba.cliente(propiedades.secret(), "C".repeat(20));

        pedirMisSolicitudes(token).andExpect(status().isOk());
    }

    @Test
    @DisplayName("403: token válido sin el claim roles")
    void sinRoles() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", null, "CLI-001",
                Instant.now().plusSeconds(3600));

        pedirMisSolicitudes(token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    @DisplayName("403: un token de ANALISTA no puede ver las solicitudes de un cliente")
    void analistaNoVeLasDeUnCliente() throws Exception {
        pedirMisSolicitudes(TokensDePrueba.analista(propiedades.secret())).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("401 sin token y 403 con token para rutas fuera de las reglas (denyAll)")
    void rutasNoListadas() throws Exception {
        mvc.perform(get("/api/otra-cosa")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/otra-cosa").header("Authorization",
                        "Bearer " + TokensDePrueba.cliente(propiedades.secret(), "CLI-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }
}
