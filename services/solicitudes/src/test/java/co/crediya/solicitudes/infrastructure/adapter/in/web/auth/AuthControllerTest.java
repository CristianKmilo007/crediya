package co.crediya.solicitudes.infrastructure.adapter.in.web.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.solicitudes.infrastructure.config.ConfiguracionWebDePrueba;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pruebas del login: se emite un token real (HS256) y se valida con el mismo decodificador que usa el
 * resto de la API, de modo que se comprueban los claims y la firma de extremo a extremo.
 */
@WebMvcTest(AuthController.class)
@Import({ConfiguracionWebDePrueba.class, DirectorioUsuariosDemo.class, EmisorTokens.class})
class AuthControllerTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtDecoder decodificador;
    @Autowired
    JsonMapper json;

    private String login(String usuario, String clave) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"" + usuario + "\", \"clave\": \"" + clave + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("200: un cliente recibe un token con sub, nombre, clienteId y roles")
    void loginCliente() throws Exception {
        String cuerpo = login("cliente1", "cliente123");

        assertThat(json.readTree(cuerpo).get("usuario").asString()).isEqualTo("cliente1");
        assertThat(json.readTree(cuerpo).get("nombre").asString()).isEqualTo("Ana Gómez");
        assertThat(json.readTree(cuerpo).get("rol").asString()).isEqualTo("CLIENTE");
        assertThat(json.readTree(cuerpo).get("clienteId").asString()).isEqualTo("CLI-001");

        Jwt token = decodificador.decode(json.readTree(cuerpo).get("token").asString());
        assertThat(token.getSubject()).isEqualTo("cliente1");
        assertThat(token.getClaimAsString("nombre")).isEqualTo("Ana Gómez");
        assertThat(token.getClaimAsString("clienteId")).isEqualTo("CLI-001");
        assertThat(token.getClaimAsStringList("roles")).isEqualTo(List.of("CLIENTE"));
        assertThat(token.getHeaders()).containsEntry("alg", "HS256");
        // Vigencia de 2 horas.
        assertThat(Duration.between(token.getIssuedAt(), token.getExpiresAt())).isEqualTo(Duration.ofHours(2));
        assertThat(token.getExpiresAt()).isAfter(Instant.now().plus(Duration.ofMinutes(119)));
    }

    @Test
    @DisplayName("200: IAS Software ingresa con su propia clave y su propio clienteId; la clave de los otros clientes no le sirve")
    void loginIasSoftware() throws Exception {
        String cuerpo = login("iassoftware", "iassoftware123");

        assertThat(json.readTree(cuerpo).get("nombre").asString()).isEqualTo("IAS Software");
        assertThat(json.readTree(cuerpo).get("rol").asString()).isEqualTo("CLIENTE");
        Jwt token = decodificador.decode(json.readTree(cuerpo).get("token").asString());
        assertThat(token.getClaimAsString("clienteId")).isEqualTo("CLI-003");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"iassoftware\", \"clave\": \"cliente123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("200: Keppri ingresa con su propia clave y su propio clienteId; la clave de los otros clientes no le sirve")
    void loginKeppri() throws Exception {
        String cuerpo = login("keppri", "keppri123");

        assertThat(json.readTree(cuerpo).get("nombre").asString()).isEqualTo("Keppri");
        assertThat(json.readTree(cuerpo).get("rol").asString()).isEqualTo("CLIENTE");
        Jwt token = decodificador.decode(json.readTree(cuerpo).get("token").asString());
        assertThat(token.getClaimAsString("clienteId")).isEqualTo("CLI-004");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"keppri\", \"clave\": \"cliente123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("200: Tata Consultancy ingresa con su propia clave y su propio clienteId; la clave de los otros clientes no le sirve")
    void loginTataConsultancy() throws Exception {
        String cuerpo = login("tataconsultancy", "tataconsultancy123");

        assertThat(json.readTree(cuerpo).get("nombre").asString()).isEqualTo("Tata Consultancy");
        assertThat(json.readTree(cuerpo).get("rol").asString()).isEqualTo("CLIENTE");
        Jwt token = decodificador.decode(json.readTree(cuerpo).get("token").asString());
        assertThat(token.getClaimAsString("clienteId")).isEqualTo("CLI-005");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"tataconsultancy\", \"clave\": \"cliente123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("200: el analista recibe el rol ANALISTA y no tiene clienteId")
    void loginAnalista() throws Exception {
        String cuerpo = login("analista1", "analista123");

        Jwt token = decodificador.decode(json.readTree(cuerpo).get("token").asString());
        assertThat(token.getClaimAsStringList("roles")).isEqualTo(List.of("ANALISTA"));
        assertThat(token.getClaimAsString("clienteId")).isNull();
        assertThat(json.readTree(cuerpo).get("clienteId").isNull()).isTrue();
    }

    @Test
    @DisplayName("401 CREDENCIALES_INVALIDAS: clave incorrecta")
    void claveIncorrecta() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"cliente1\", \"clave\": \"otra\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("CREDENCIALES_INVALIDAS"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
    }

    @Test
    @DisplayName("401 CREDENCIALES_INVALIDAS: usuario inexistente (mismo mensaje que la clave incorrecta)")
    void usuarioInexistente() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"fantasma\", \"clave\": \"cliente123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("CREDENCIALES_INVALIDAS"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: una clave de más de 72 caracteres no llega a BCrypt")
    void claveDemasiadoLarga() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"cliente1\", \"clave\": \"" + "a".repeat(73) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.detalles[0]").value(org.hamcrest.Matchers.containsString("clave")));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: un usuario de más de 50 caracteres")
    void usuarioDemasiadoLargo() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"" + "u".repeat(51) + "\", \"clave\": \"cliente123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.detalles[0]").value(org.hamcrest.Matchers.containsString("usuario")));
    }

    @Test
    @DisplayName("401, no 500: una clave de 72 caracteres con tildes (más de 72 bytes) se rechaza como credencial inválida")
    void claveLargaEnBytesNoProvocaError500() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"cliente1\", \"clave\": \"" + "ñ".repeat(72) + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("CREDENCIALES_INVALIDAS"));
    }

    @Test
    @DisplayName("401, no 500: usuario inexistente con una clave de 72 caracteres y más de 72 bytes se compara contra el hash de relleno")
    void usuarioInexistenteConClaveLargaEnBytes() throws Exception {
        // 72 "ñ" = 72 caracteres (pasa @Size) pero 144 bytes en UTF-8 (más que el límite de BCrypt).
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\": \"fantasma\", \"clave\": \"" + "ñ".repeat(72) + "\"}")
                        .characterEncoding("UTF-8"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("CREDENCIALES_INVALIDAS"));
    }

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: GET sobre el login (ruta pública, método incorrecto)")
    void loginSoloAceptaPost() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: faltan usuario y clave")
    void cuerpoVacio() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.detalles.length()").value(2));
    }
}
