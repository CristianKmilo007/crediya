package co.crediya.notificaciones.infrastructure.adapter.in.web;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.notificaciones.TokensDePrueba;
import co.crediya.notificaciones.application.port.in.ListarMisNotificacionesUseCase;
import co.crediya.notificaciones.domain.ClienteId;
import co.crediya.notificaciones.domain.Notificacion;
import co.crediya.notificaciones.infrastructure.config.ConfiguracionWebDePrueba;
import co.crediya.notificaciones.infrastructure.config.JwtProperties;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Pruebas de la capa web de {@code GET /api/notificaciones}: forma de la respuesta y origen del cliente. */
@WebMvcTest(NotificacionController.class)
@Import(ConfiguracionWebDePrueba.class)
class NotificacionControllerTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtProperties propiedades;

    @MockitoBean
    ListarMisNotificacionesUseCase listarMias;

    private String bearer(String clienteId) {
        return "Bearer " + new TokensDePrueba(propiedades.secret()).cliente(clienteId);
    }

    @Test
    @DisplayName("200: lista {id, tipo, mensaje, ocurridoEn} y pide al caso de uso las del cliente del TOKEN")
    void lista() throws Exception {
        ClienteId cliente = new ClienteId("CLI-001");
        Notificacion n = Notificacion.creditoDesembolsado(UUID.randomUUID(), Instant.parse("2026-12-17T10:00:00Z"),
                cliente, new co.crediya.notificaciones.domain.Dinero(new java.math.BigDecimal("1000000")));
        when(listarMias.listar(cliente)).thenReturn(List.of(n));

        mvc.perform(get("/api/notificaciones").header("Authorization", bearer("CLI-001")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(n.id().toString()))
                .andExpect(jsonPath("$[0].tipo").value("CREDITO_DESEMBOLSADO"))
                .andExpect(jsonPath("$[0].mensaje").value("Su crédito por $1.000.000,00 fue desembolsado."))
                .andExpect(jsonPath("$[0].ocurridoEn").value("2026-12-17T10:00:00Z"))
                // Solo los cuatro campos del contrato: sin clienteId ni eventoId.
                .andExpect(jsonPath("$[0].length()").value(4));
        verify(listarMias).listar(cliente);
    }

    @Test
    @DisplayName("200: sin notificaciones responde una lista vacía")
    void vacia() throws Exception {
        when(listarMias.listar(new ClienteId("CLI-002"))).thenReturn(List.of());

        mvc.perform(get("/api/notificaciones").header("Authorization", bearer("CLI-002")))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    @DisplayName("un parámetro clienteId en la URL se ignora: el cliente siempre sale del token")
    void ignoraElParametro() throws Exception {
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of());

        mvc.perform(get("/api/notificaciones?clienteId=CLI-999").header("Authorization", bearer("CLI-001")))
                .andExpect(status().isOk());

        verify(listarMias).listar(new ClienteId("CLI-001"));
    }

    @Test
    @DisplayName("HEAD con token de CLIENTE responde 200 sin cuerpo (se trata como GET)")
    void headSeTrataComoGet() throws Exception {
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of());

        mvc.perform(head("/api/notificaciones").header("Authorization", bearer("CLI-001")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("406 TIPO_DE_RESPUESTA_NO_SOPORTADO: Accept que no admite JSON, con cuerpo JSON de CrediYa")
    void tipoDeRespuesta() throws Exception {
        mvc.perform(get("/api/notificaciones").header("Authorization", bearer("CLI-001")).accept(MediaType.TEXT_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_RESPUESTA_NO_SOPORTADO"));
    }
}
