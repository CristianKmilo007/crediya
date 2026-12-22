package co.crediya.cartera.infrastructure.adapter.in.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.in.PagarConTarjetaUseCase;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.infrastructure.config.ConfiguracionWebDePrueba;
import java.math.BigDecimal;
import java.util.UUID;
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
 * Pruebas de la capa web del pago con tarjeta guardada: formato de la petición (400), la forma de la respuesta (la misma
 * del pago en línea), cada error de negocio con su estado y su código, y la seguridad. El caso de uso es un doble de
 * Mockito.
 */
@WebMvcTest(PagoConTarjetaController.class)
@Import(ConfiguracionWebDePrueba.class)
class PagoConTarjetaControllerTest {

    private static final UUID CREDITO_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final String RUTA = "/api/creditos/{id}/cuotas/{numero}/pago-con-tarjeta";
    private static final String CUERPO_VALIDO = "{\"tarjetaId\":\"k9x2abc\",\"deviceSessionId\":\"sesion_ABC-123\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PagarConTarjetaUseCase pagar;

    private static RequestPostProcessor cliente() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))
                .jwt(token -> token.claim("clienteId", CLIENTE.valor()).claim("nombre", "Ana Pérez"));
    }

    private static RequestPostProcessor analista() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ANALISTA"));
    }

    private void pagoCon(String cuerpo, RequestPostProcessor quien, int cuota) throws Exception {
        mvc.perform(post(RUTA, CREDITO_ID, cuota).with(quien).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("200: la identidad sale del token y la respuesta es la misma del pago en línea")
    void paga() throws Exception {
        IntentoPagoId intento = IntentoPagoId.nuevo();
        when(pagar.pagar(new CreditoId(CREDITO_ID), CLIENTE, 1, "k9x2abc", "sesion_ABC-123")).thenReturn(
                new PagoEnLinea(intento, new CreditoId(CREDITO_ID), 1, new Dinero(new BigDecimal("936496.68")),
                        EstadoIntentoPago.APROBADO, null, null));

        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intentoId").value(intento.toString()))
                .andExpect(jsonPath("$.creditoId").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$.numeroCuota").value(1))
                .andExpect(jsonPath("$.estado").value("APROBADO"))
                .andExpect(jsonPath("$.urlPago").value(nullValue()))
                .andExpect(jsonPath("$.motivo").value(nullValue()))
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(content().string(containsString("\"valor\":936496.68")));
    }

    @Test
    @DisplayName("200: un pendiente de 3D Secure entrega la URL y un rechazo entrega el motivo")
    void urlYMotivo() throws Exception {
        when(pagar.pagar(any(), any(), eq(1), any(), any())).thenReturn(new PagoEnLinea(IntentoPagoId.nuevo(),
                new CreditoId(CREDITO_ID), 1, Dinero.pesos(1), EstadoIntentoPago.PENDIENTE,
                "https://banco.prueba/3ds", null));
        when(pagar.pagar(any(), any(), eq(2), any(), any())).thenReturn(new PagoEnLinea(IntentoPagoId.nuevo(),
                new CreditoId(CREDITO_ID), 2, Dinero.pesos(1), EstadoIntentoPago.RECHAZADO, null,
                "El banco rechazó la tarjeta."));

        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.urlPago").value("https://banco.prueba/3ds"));
        mvc.perform(post(RUTA, CREDITO_ID, 2).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.motivo").value("El banco rechazó la tarjeta."));
    }

    @ParameterizedTest(name = "400: cuerpo {0}")
    @ValueSource(strings = {
            "{}",
            "{\"tarjetaId\":\"k9x2abc\"}",
            "{\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"K9X2ABC\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"con espacio\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"../x\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"a-b\",\"deviceSessionId\":\"sesion1\"}",
            "{\"tarjetaId\":\"k9x2abc\",\"deviceSessionId\":\"con espacio\"}",
            "{\"tarjetaId\":\"k9x2abc\",\"deviceSessionId\":\"sesion\\n1\"}",
            "{\"tarjetaId\":\"k9x2abc\",\"deviceSessionId\":\"sesion/1\"}",
            "no es json"})
    @DisplayName("400 DATOS_INVALIDOS: campos que faltan, vacíos o con caracteres fuera del juego permitido")
    void rechazaCuerposInvalidos(String cuerpo) throws Exception {
        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        verifyNoInteractions(pagar);
    }

    @Test
    @DisplayName("400: sin cuerpo; un tarjetaId de 65 caracteres y un deviceSessionId de 256 se rechazan; 64 y 255 se aceptan")
    void limitesDeLongitud() throws Exception {
        String t64 = "a".repeat(64);
        String s255 = "b".repeat(255);
        when(pagar.pagar(any(), any(), anyInt(), any(), any())).thenReturn(new PagoEnLinea(IntentoPagoId.nuevo(),
                new CreditoId(CREDITO_ID), 1, Dinero.pesos(1), EstadoIntentoPago.APROBADO, null, null));

        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente())).andExpect(status().isBadRequest());
        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tarjetaId\":\"" + t64 + "\",\"deviceSessionId\":\"" + s255 + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tarjetaId\":\"" + t64 + "a\",\"deviceSessionId\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tarjetaId\":\"x\",\"deviceSessionId\":\"" + s255 + "b\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("cada error de negocio sale con su estado y su código: 409 (tres), 404 (dos) y 503")
    void errores() throws Exception {
        when(pagar.pagar(any(), any(), eq(1), any(), any())).thenThrow(new ConflictoDeEstadoException(
                CodigoError.TARJETAS_NO_DISPONIBLES, "Guardar tarjetas no está disponible en este ambiente."));
        when(pagar.pagar(any(), any(), eq(2), any(), any())).thenThrow(new ConflictoDeEstadoException(
                CodigoError.PAGINA_DE_PAGO_ABIERTA, "Openpay no permitió cerrar la página de pago"));
        when(pagar.pagar(any(), any(), eq(3), any(), any())).thenThrow(new ConflictoDeEstadoException(
                CodigoError.PAGO_EN_CURSO, "Ya hay un pago en curso"));
        when(pagar.pagar(any(), any(), eq(4), any(), any())).thenThrow(new RecursoNoEncontradoException(
                CodigoError.TARJETA_NO_ENCONTRADA, "No se encontró la tarjeta."));
        when(pagar.pagar(any(), any(), eq(5), any(), any())).thenThrow(
                RecursoNoEncontradoException.credito(new CreditoId(CREDITO_ID)));
        when(pagar.pagar(any(), any(), eq(6), any(), any())).thenThrow(new PasarelaNoDisponibleException());

        mvc.perform(post(RUTA, CREDITO_ID, 1).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("TARJETAS_NO_DISPONIBLES"));
        mvc.perform(post(RUTA, CREDITO_ID, 2).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("PAGINA_DE_PAGO_ABIERTA"));
        mvc.perform(post(RUTA, CREDITO_ID, 3).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("PAGO_EN_CURSO"));
        mvc.perform(post(RUTA, CREDITO_ID, 4).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("TARJETA_NO_ENCONTRADA"));
        mvc.perform(post(RUTA, CREDITO_ID, 5).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"));
        mvc.perform(post(RUTA, CREDITO_ID, 6).with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("PASARELA_NO_DISPONIBLE"));
    }

    @Test
    @DisplayName("401 sin token y 403 para un analista")
    void seguridad() throws Exception {
        mvc.perform(post(RUTA, CREDITO_ID, 1).contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(RUTA, CREDITO_ID, 1).with(analista()).contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_VALIDO))
                .andExpect(status().isForbidden());
        verifyNoInteractions(pagar);
    }
}
