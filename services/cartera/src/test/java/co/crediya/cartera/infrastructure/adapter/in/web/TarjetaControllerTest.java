package co.crediya.cartera.infrastructure.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.cartera.application.port.in.EliminarTarjetaUseCase;
import co.crediya.cartera.application.port.in.GuardarTarjetaUseCase;
import co.crediya.cartera.application.port.in.ListarTarjetasUseCase;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.Tarjeta;
import co.crediya.cartera.infrastructure.config.ConfiguracionWebDePrueba;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Pruebas de la capa web de las tarjetas guardadas: formato de la petición (400), cada error de negocio con su estado
 * y su código, y la forma del cuerpo de cada respuesta. Los casos de uso son dobles de Mockito.
 */
@WebMvcTest(TarjetaController.class)
@Import(ConfiguracionWebDePrueba.class)
class TarjetaControllerTest {

    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final Tarjeta TARJETA = new Tarjeta("k9x2abc", "visa", "1111", "ANA PEREZ", "12", "29",
            "Banco de Prueba", "credit");
    private static final String CUERPO_VALIDO = "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"sesion_ABC-123\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GuardarTarjetaUseCase guardar;
    @MockitoBean
    ListarTarjetasUseCase listar;
    @MockitoBean
    EliminarTarjetaUseCase eliminar;

    private static RequestPostProcessor cliente() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))
                .jwt(token -> token.claim("clienteId", CLIENTE.valor()).claim("nombre", "Ana Pérez"));
    }

    private static RequestPostProcessor analista() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ANALISTA"));
    }

    @Test
    @DisplayName("200: GET lista las tarjetas del cliente del token, con los ocho campos del contrato")
    void lista() throws Exception {
        when(listar.listar(CLIENTE)).thenReturn(List.of(TARJETA));

        mvc.perform(get("/api/creditos/tarjetas").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("k9x2abc"))
                .andExpect(jsonPath("$[0].marca").value("visa"))
                .andExpect(jsonPath("$[0].terminacion").value("1111"))
                .andExpect(jsonPath("$[0].titular").value("ANA PEREZ"))
                .andExpect(jsonPath("$[0].mesVencimiento").value("12"))
                .andExpect(jsonPath("$[0].anioVencimiento").value("29"))
                .andExpect(jsonPath("$[0].banco").value("Banco de Prueba"))
                .andExpect(jsonPath("$[0].tipo").value("credit"))
                .andExpect(jsonPath("$[0].length()").value(8));
    }

    @Test
    @DisplayName("201: POST guarda la tarjeta con la identidad del token y responde la tarjeta")
    void guarda() throws Exception {
        when(guardar.guardar(CLIENTE, "Ana Pérez", "kqh8abc123", "sesion_ABC-123")).thenReturn(TARJETA);

        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("k9x2abc"))
                .andExpect(jsonPath("$.terminacion").value("1111"));
    }

    @ParameterizedTest(name = "400: cuerpo {0}")
    @ValueSource(strings = {
            "{}",
            "{\"tokenId\":\"kqh8abc123\"}",
            "{\"deviceSessionId\":\"sesion1\"}",
            "{\"tokenId\":\"\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tokenId\":\"con espacio\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tokenId\":\"../x\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tokenId\":\"a-b\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"con espacio\"}",
            "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"sesion\\n1\"}",
            "{\"tokenId\":\"kqh8abc123\",\"deviceSessionId\":\"sesion/1\"}",
            "no es json"})
    @DisplayName("400 DATOS_INVALIDOS: campos que faltan, vacíos o con caracteres fuera del juego permitido")
    void rechazaCuerposInvalidos(String cuerpo) throws Exception {
        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        verifyNoInteractions(guardar);
    }

    @Test
    @DisplayName("400: un tokenId de 65 caracteres y un deviceSessionId de 256 se rechazan; 64 y 255 se aceptan")
    void limitesDeLongitud() throws Exception {
        when(guardar.guardar(eq(CLIENTE), any(), any(), any())).thenReturn(TARJETA);
        String t64 = "a".repeat(64);
        String s255 = "b".repeat(255);

        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenId\":\"" + t64 + "\",\"deviceSessionId\":\"" + s255 + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenId\":\"" + t64 + "a\",\"deviceSessionId\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenId\":\"x\",\"deviceSessionId\":\"" + s255 + "b\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("204: DELETE borra la tarjeta del cliente del token")
    void borra() throws Exception {
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "k9x2abc").with(cliente()))
                .andExpect(status().isNoContent());
        verify(eliminar).eliminar(CLIENTE, "k9x2abc");
    }

    @ParameterizedTest(name = "400: tarjetaId {0}")
    @ValueSource(strings = {"ABC", "con%20espacio", "a-b", "a_b", "%2e%2e", "a.b", "k9x2abc%0A"})
    @DisplayName("400: un tarjetaId fuera de ^[a-z0-9]{1,64}$ no llega al caso de uso")
    void rechazaIdsInvalidos(String id) throws Exception {
        mvc.perform(delete("/api/creditos/tarjetas/" + id).with(cliente()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(eliminar);
    }

    @Test
    @DisplayName("400: un tarjetaId de 65 caracteres se rechaza y uno de 64 se acepta")
    void longitudDelId() throws Exception {
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "a".repeat(64)).with(cliente()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "a".repeat(65)).with(cliente()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("cada error de negocio sale con su estado y su código: 409, 422 y 404")
    void errores() throws Exception {
        when(guardar.guardar(any(), any(), any(), any()))
                .thenThrow(new ConflictoDeEstadoException(CodigoError.TARJETA_YA_GUARDADA, "Esta tarjeta ya está guardada."))
                .thenThrow(new ReglaDeNegocioException(CodigoError.TARJETA_VENCIDA, "La tarjeta está vencida."))
                .thenThrow(new PasarelaNoDisponibleException());
        when(listar.listar(any()))
                .thenThrow(new ConflictoDeEstadoException(CodigoError.TARJETAS_NO_DISPONIBLES,
                        "Guardar tarjetas no está disponible en este ambiente."));
        org.mockito.Mockito.doThrow(new RecursoNoEncontradoException(CodigoError.TARJETA_NO_ENCONTRADA,
                "No se encontró la tarjeta.")).when(eliminar).eliminar(any(), any());

        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("TARJETA_YA_GUARDADA"));
        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("TARJETA_VENCIDA"));
        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("PASARELA_NO_DISPONIBLE"));
        mvc.perform(get("/api/creditos/tarjetas").with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("TARJETAS_NO_DISPONIBLES"))
                .andExpect(jsonPath("$.mensaje").value("Guardar tarjetas no está disponible en este ambiente."));
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "k9x2abc").with(cliente()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("TARJETA_NO_ENCONTRADA"));
    }

    @Test
    @DisplayName("al guardar con 10 tarjetas ya guardadas: 409 TARJETAS_LIMITE con su mensaje")
    void limiteDeTarjetas() throws Exception {
        when(guardar.guardar(any(), any(), any(), any()))
                .thenThrow(new ConflictoDeEstadoException(CodigoError.TARJETAS_LIMITE,
                        "Ya tiene 10 tarjetas guardadas. Borre una para guardar otra."));

        mvc.perform(post("/api/creditos/tarjetas").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("TARJETAS_LIMITE"))
                .andExpect(jsonPath("$.mensaje").value("Ya tiene 10 tarjetas guardadas. Borre una para guardar otra."));
    }

    @Test
    @DisplayName("401 sin token y 403 para un analista, en los tres endpoints")
    void seguridad() throws Exception {
        mvc.perform(get("/api/creditos/tarjetas")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/creditos/tarjetas").contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "k9x2abc")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/creditos/tarjetas").with(analista())).andExpect(status().isForbidden());
        mvc.perform(post("/api/creditos/tarjetas").with(analista()).contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_VALIDO)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/creditos/tarjetas/{id}", "k9x2abc").with(analista()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(guardar, listar, eliminar);
    }
}
