package co.crediya.solicitudes.infrastructure.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.solicitudes.application.port.in.SimularCreditoUseCase;
import co.crediya.solicitudes.domain.CodigoError;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.ReglaDeNegocioException;
import co.crediya.solicitudes.domain.Simulacion;
import co.crediya.solicitudes.domain.TasaInteres;
import co.crediya.solicitudes.infrastructure.config.ConfiguracionWebDePrueba;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Prueba de la capa web de la simulación con MockMvc: HTTP simulado en memoria, caso de uso falso.
 * Es parecido a probar un controlador de NestJS con {@code supertest} y un servicio simulado.
 */
@WebMvcTest(SimulacionController.class)
@Import(ConfiguracionWebDePrueba.class)
class SimulacionControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SimularCreditoUseCase simularCredito;

    @Autowired
    org.springframework.data.redis.core.StringRedisTemplate redis;

    @Test
    @DisplayName("429 LIMITE_EXCEDIDO con Retry-After cuando el contador de Redis supera el límite")
    void limiteExcedido() throws Exception {
        when(redis.opsForValue().increment(org.mockito.ArgumentMatchers.anyString())).thenReturn(31L);

        try {
            mvc.perform(get("/api/simulaciones").param("monto", "10000000").param("plazo", "12"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Retry-After"))
                    .andExpect(jsonPath("$.codigo").value("LIMITE_EXCEDIDO"))
                    .andExpect(jsonPath("$.mensaje").isNotEmpty())
                    .andExpect(jsonPath("$.detalles").isEmpty());
        } finally {
            when(redis.opsForValue().increment(org.mockito.ArgumentMatchers.anyString())).thenReturn(0L);
        }
    }

    @Test
    @DisplayName("200: devuelve la simulación sin necesidad de token")
    void simulaSinAutenticacion() throws Exception {
        when(simularCredito.simular(any(), any())).thenReturn(
                Simulacion.calcular(Dinero.pesos(10_000_000), new PlazoMeses(12), TasaInteres.deTexto("24.50")));

        mvc.perform(get("/api/simulaciones").param("monto", "10000000").param("plazo", "12"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"monto\":10000000.00")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"cuotaMensual\":936496.68")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"tasaEfectivaAnual\":24.50")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"tasaMensual\":1.8429")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"totalAPagar\":11237960.16")))
                .andExpect(jsonPath("$.plazoMeses").value(12));
    }

    @Test
    @DisplayName("los montos de la simulación salen con 2 decimales exactos en el JSON crudo, sin notación científica")
    void montosConDosDecimalesEnElTextoJson() throws Exception {
        // Cuota de 291234.50: un número con un solo decimal ("291234.5") o en notación científica ("2.912345E+5")
        // también es JSON válido, pero rompería el contrato de formato de la API.
        when(simularCredito.simular(any(), any())).thenReturn(new Simulacion(Dinero.pesos(10_000_000),
                new PlazoMeses(12), TasaInteres.deTexto("24.50"), new Dinero(new java.math.BigDecimal("291234.50")),
                new Dinero(new java.math.BigDecimal("3494814.00"))));

        mvc.perform(get("/api/simulaciones").param("monto", "10000000").param("plazo", "12"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"cuotaMensual\":291234.50")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"totalAPagar\":3494814.00")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"monto\":10000000.00")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("E+"))));
    }

    @Test
    @DisplayName("406 TIPO_DE_RESPUESTA_NO_SOPORTADO: Accept: application/xml en una ruta pública")
    void tipoDeRespuestaNoAceptable() throws Exception {
        when(simularCredito.simular(any(), any())).thenReturn(
                Simulacion.calcular(Dinero.pesos(10_000_000), new PlazoMeses(12), TasaInteres.deTexto("24.50")));

        mvc.perform(get("/api/simulaciones").param("monto", "10000000").param("plazo", "12")
                        .accept(org.springframework.http.MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_RESPUESTA_NO_SOPORTADO"));
    }

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: POST sobre la simulación (ruta pública, método incorrecto)")
    void simulacionSoloAceptaGet() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/simulaciones"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: falta un parámetro")
    void faltaParametro() throws Exception {
        mvc.perform(get("/api/simulaciones").param("monto", "10000000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles").isArray());
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: el monto no es un número")
    void montoNoNumerico() throws Exception {
        mvc.perform(get("/api/simulaciones").param("monto", "abc").param("plazo", "12"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: el plazo es negativo")
    void plazoNegativo() throws Exception {
        mvc.perform(get("/api/simulaciones").param("monto", "5000000").param("plazo", "-3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.detalles[0]").value(org.hamcrest.Matchers.containsString("plazo")));
    }

    @Test
    @DisplayName("422 MONTO_FUERA_DE_RANGO: la regla de negocio la decide el dominio")
    void montoFueraDeRango() throws Exception {
        when(simularCredito.simular(any(), any())).thenThrow(new ReglaDeNegocioException(
                CodigoError.MONTO_FUERA_DE_RANGO, "El monto debe estar entre 1000000.00 y 50000000.00 COP"));

        mvc.perform(get("/api/simulaciones").param("monto", "500").param("plazo", "12"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("MONTO_FUERA_DE_RANGO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles").isEmpty());
    }
}
