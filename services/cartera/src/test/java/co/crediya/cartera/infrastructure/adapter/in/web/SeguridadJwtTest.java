package co.crediya.cartera.infrastructure.adapter.in.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.cartera.TokensDePrueba;
import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.infrastructure.config.ConfiguracionWebDePrueba;
import co.crediya.cartera.infrastructure.config.JwtProperties;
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
@WebMvcTest(CreditoController.class)
@Import(ConfiguracionWebDePrueba.class)
class SeguridadJwtTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtProperties propiedades;

    @MockitoBean
    ListarMisCreditosUseCase listarMios;
    @MockitoBean
    ObtenerCreditoUseCase obtener;
    @MockitoBean
    ListarMovimientosUseCase listarMovimientos;
    @MockitoBean
    PagarCuotaUseCase pagar;

    private TokensDePrueba tokens;

    @BeforeEach
    void preparar() {
        tokens = new TokensDePrueba(propiedades.secret());
        when(listarMios.listar(new ClienteId("CLI-001"))).thenReturn(List.of());
    }

    private ResultActions pedirCreditos(String token) throws Exception {
        return mvc.perform(get("/api/creditos").header("Authorization", "Bearer " + token));
    }

    private void esperarNoAutenticado(ResultActions resultado) throws Exception {
        resultado.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @Test
    @DisplayName("200: un token firmado con el secreto compartido, con exp, roles y clienteId, es aceptado")
    void tokenValido() throws Exception {
        pedirCreditos(tokens.cliente("CLI-001")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("401: token vencido")
    void tokenVencido() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001",
                Instant.now().minusSeconds(3600));

        esperarNoAutenticado(pedirCreditos(token));
    }

    @Test
    @DisplayName("401: token firmado con otra clave")
    void firmadoConOtraClave() throws Exception {
        String token = TokensDePrueba.emitir("otro-secreto-distinto-de-al-menos-32-caracteres!!", "cliente1",
                List.of("CLIENTE"), "CLI-001", Instant.now().plusSeconds(3600));

        esperarNoAutenticado(pedirCreditos(token));
    }

    @Test
    @DisplayName("401: token sin firma (alg=none)")
    void tokenSinFirma() throws Exception {
        esperarNoAutenticado(pedirCreditos(TokensDePrueba.sinFirma()));
    }

    @Test
    @DisplayName("401: token sin el claim exp (no caduca nunca)")
    void tokenSinExpiracion() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001", null);

        esperarNoAutenticado(pedirCreditos(token));
    }

    @Test
    @DisplayName("401: token de CLIENTE sin clienteId, o con clienteId en blanco")
    void clienteSinClienteId() throws Exception {
        for (String clienteId : new String[] {null, "  "}) {
            String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), clienteId,
                    Instant.now().plusSeconds(3600));

            esperarNoAutenticado(pedirCreditos(token));
        }
    }

    @Test
    @DisplayName("403: token válido sin el claim roles")
    void sinRoles() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", null, "CLI-001",
                Instant.now().plusSeconds(3600));

        pedirCreditos(token).andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    @DisplayName("403: token válido de un ANALISTA (que no necesita clienteId) no accede a cartera")
    void analista() throws Exception {
        pedirCreditos(tokens.analista()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("401 sin token y 403 con token para rutas que no están en la lista de permitidas (denyAll)")
    void rutasNoListadas() throws Exception {
        mvc.perform(get("/api/otra-cosa")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/otra-cosa").header("Authorization", "Bearer " + tokens.cliente("CLI-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }
}
