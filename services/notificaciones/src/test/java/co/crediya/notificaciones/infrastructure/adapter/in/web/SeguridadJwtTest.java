package co.crediya.notificaciones.infrastructure.adapter.in.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.notificaciones.TokensDePrueba;
import co.crediya.notificaciones.application.port.in.ListarMisNotificacionesUseCase;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.infrastructure.config.ConfiguracionWebDePrueba;
import co.crediya.notificaciones.infrastructure.config.JwtProperties;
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
 * Pruebas de la validación REAL de tokens: aquí NO se usa {@code jwt()} (que se salta la validación); se firman tokens
 * de verdad y viajan en el encabezado {@code Authorization}, de modo que pasan por el decodificador, los validadores y
 * las reglas de {@code SecurityConfig}.
 *
 * <p>Regla: todo token inválido responde 401 NO_AUTENTICADO; un token válido sin permiso responde 403. Los casos de
 * rutas y métodos son los de la tabla "Qué responde una ruta que no existe" del README.
 */
@WebMvcTest(NotificacionController.class)
@Import(ConfiguracionWebDePrueba.class)
class SeguridadJwtTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtProperties propiedades;

    @MockitoBean
    ListarMisNotificacionesUseCase listarMias;

    private TokensDePrueba tokens;

    @BeforeEach
    void preparar() {
        tokens = new TokensDePrueba(propiedades.secret());
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of());
    }

    private ResultActions pedir(String token) throws Exception {
        return mvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + token));
    }

    private void esperarNoAutenticado(ResultActions resultado) throws Exception {
        resultado.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @Test
    @DisplayName("200: un token firmado con el secreto compartido, con exp, roles y clienteId, es aceptado")
    void tokenValido() throws Exception {
        pedir(tokens.cliente("CLI-001")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("401: sin token")
    void sinToken() throws Exception {
        esperarNoAutenticado(mvc.perform(get("/api/notificaciones")));
    }

    @Test
    @DisplayName("401: token vencido")
    void tokenVencido() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001",
                Instant.now().minusSeconds(3600));

        esperarNoAutenticado(pedir(token));
    }

    @Test
    @DisplayName("401: token firmado con otra clave")
    void firmadoConOtraClave() throws Exception {
        String token = TokensDePrueba.emitir("otro-secreto-distinto-de-al-menos-32-caracteres!!", "cliente1",
                List.of("CLIENTE"), "CLI-001", Instant.now().plusSeconds(3600));

        esperarNoAutenticado(pedir(token));
    }

    @Test
    @DisplayName("401: token sin firma (alg=none)")
    void tokenSinFirma() throws Exception {
        esperarNoAutenticado(pedir(TokensDePrueba.sinFirma()));
    }

    @Test
    @DisplayName("401: token sin el claim exp (no caduca nunca)")
    void tokenSinExpiracion() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), "CLI-001", null);

        esperarNoAutenticado(pedir(token));
    }

    @Test
    @DisplayName("401: token de CLIENTE sin clienteId, o con clienteId en blanco")
    void clienteSinClienteId() throws Exception {
        for (String clienteId : new String[] {null, "  "}) {
            String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"), clienteId,
                    Instant.now().plusSeconds(3600));

            esperarNoAutenticado(pedir(token));
        }
    }

    @Test
    @DisplayName("401: clienteId de más de 20 caracteres (la columna cliente_id es VARCHAR(20)); 20 exactos se acepta")
    void clienteIdDemasiadoLargo() throws Exception {
        esperarNoAutenticado(pedir(TokensDePrueba.emitir(propiedades.secret(), "cliente1", List.of("CLIENTE"),
                "C".repeat(21), Instant.now().plusSeconds(3600))));

        String exacto = "C".repeat(20);
        when(listarMias.listar(new ClienteId(exacto))).thenReturn(List.of());
        pedir(tokens.cliente(exacto)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("403: token válido sin el claim roles")
    void sinRoles() throws Exception {
        String token = TokensDePrueba.emitir(propiedades.secret(), "cliente1", null, "CLI-001",
                Instant.now().plusSeconds(3600));

        pedir(token).andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    @DisplayName("403: token válido de un ANALISTA (que no necesita clienteId), con GET y con HEAD")
    void analista() throws Exception {
        pedir(tokens.analista()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        // HEAD no cae en otra regla: la de /api/notificaciones no depende del método.
        mvc.perform(head("/api/notificaciones").header("Authorization", "Bearer " + tokens.analista()))
                .andExpect(status().isForbidden());
    }

    // ---- Tabla "Qué responde una ruta que no existe" del README ----

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: método incorrecto en /api/notificaciones con token de CLIENTE")
    void metodoIncorrectoConToken() throws Exception {
        String bearer = "Bearer " + tokens.cliente("CLI-001");
        mvc.perform(post("/api/notificaciones").header("Authorization", bearer)).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
        mvc.perform(put("/api/notificaciones").header("Authorization", bearer)).andExpect(status().isMethodNotAllowed());
        mvc.perform(patch("/api/notificaciones").header("Authorization", bearer)).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/notificaciones").header("Authorization", bearer)).andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("401 sin token y 403 con token para una ruta desconocida (denyAll), incluso bajo /api/notificaciones")
    void rutasNoListadas() throws Exception {
        for (String ruta : new String[] {"/api/otra-cosa", "/api/notificaciones/123", "/api/notificaciones/"}) {
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
            mvc.perform(get(ruta).header("Authorization", "Bearer " + tokens.cliente("CLI-001")))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        }
    }

    @Test
    @DisplayName("el cuerpo de 401 y 403 es JSON con codigo, mensaje y detalles")
    void cuerpoDeError() throws Exception {
        mvc.perform(get("/api/notificaciones")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.mensaje").isString()).andExpect(jsonPath("$.detalles").isArray());
    }
}
