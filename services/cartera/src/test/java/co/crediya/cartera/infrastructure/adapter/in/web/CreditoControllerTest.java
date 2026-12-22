package co.crediya.cartera.infrastructure.adapter.in.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase.PagoEnLinea;
import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase.PaginaMovimientos;
import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase.PagoRealizado;
import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CodigoError;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.EstadoCredito;
import co.crediya.cartera.domain.EstadoIntentoPago;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.Movimiento;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import co.crediya.cartera.domain.SolicitudId;
import co.crediya.cartera.domain.TasaInteres;
import co.crediya.cartera.domain.TipoMovimiento;
import co.crediya.cartera.infrastructure.config.ConfiguracionWebDePrueba;
import co.crediya.cartera.infrastructure.config.PagosProperties;
import co.crediya.cartera.infrastructure.config.PagosProperties.TipoPasarela;
import co.crediya.cartera.infrastructure.config.TarjetasConfiguracion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pruebas de la capa web de cartera: caminos felices (200) y cada error de la API (400, 401, 403, 404, 405, 406, 409,
 * 415, 422, 500) con la forma del cuerpo {@code {codigo, mensaje, detalles}}.
 *
 * <p>{@code jwt()} de spring-security-test coloca un token ya validado en la petición, sin firmar nada, para probar
 * los roles sin pasar por la validación del token (esa se prueba en {@code SeguridadJwtTest}).
 */
@WebMvcTest(CreditoController.class)
@Import({ConfiguracionWebDePrueba.class, CreditoControllerTest.ControladorDeContenidoDePrueba.class})
class CreditoControllerTest {

    private static final Instant DESEMBOLSO = Instant.parse("2026-12-17T10:00:00Z");
    private static final ClienteId CLIENTE = new ClienteId("CLI-001");
    private static final UUID CREDITO_ID = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ListarMisCreditosUseCase listarMios;
    @MockitoBean
    ObtenerCreditoUseCase obtener;
    @MockitoBean
    ListarMovimientosUseCase listarMovimientos;
    @MockitoBean
    PagarCuotaUseCase pagar;
    @MockitoBean
    IniciarPagoEnLineaUseCase iniciarPagoEnLinea;
    @MockitoBean
    ConfirmarPagoEnLineaUseCase confirmarPagoEnLinea;
    @MockitoBean
    PagosProperties pagos;
    @MockitoBean
    TarjetasConfiguracion tarjetas;

    /**
     * Endpoint que solo existe en pruebas: cartera no recibe cuerpos JSON, así que sin él no habría cómo provocar un
     * 415 (tipo de contenido no soportado) y comprobar que el manejador conserva el estado de Spring.
     */
    @RestController
    @RequestMapping("/api/creditos/prueba-contenido")
    static class ControladorDeContenidoDePrueba {
        @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
        String recibir(@org.springframework.web.bind.annotation.RequestBody String cuerpo) {
            return cuerpo;
        }
    }

    private static RequestPostProcessor cliente() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))
                .jwt(j -> j.subject("cliente1").claim("clienteId", "CLI-001"));
    }

    private static RequestPostProcessor clienteConNombre() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))
                .jwt(j -> j.subject("cliente1").claim("clienteId", "CLI-001").claim("nombre", "Ana Pérez"));
    }

    private static RequestPostProcessor analista() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ANALISTA")).jwt(j -> j.subject("analista1"));
    }

    private static Credito credito() {
        Credito credito = Credito.desembolsar(new CreditoId(CREDITO_ID), new SolicitudId(UUID.randomUUID()), CLIENTE,
                Dinero.pesos(10_000_000), 12, TasaInteres.deTexto("24.50"),
                new Dinero(new BigDecimal("936496.68")), DESEMBOLSO);
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        return credito;
    }

    // ---- Caminos felices ----

    @Test
    @DisplayName("200: lista de créditos con resumen y próxima cuota; montos con 2 decimales en el texto JSON")
    void listaMisCreditos() throws Exception {
        Credito credito = credito();
        credito.aplicarPago(1, DESEMBOLSO.plusSeconds(60));
        when(listarMios.listar(CLIENTE)).thenReturn(List.of(credito));

        mvc.perform(get("/api/creditos").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$[0].plazoMeses").value(12))
                .andExpect(jsonPath("$[0].cuotasPagadas").value(1))
                .andExpect(jsonPath("$[0].estado").value("VIGENTE"))
                .andExpect(jsonPath("$[0].desembolsadoEn").value("2026-12-17T10:00:00Z"))
                .andExpect(jsonPath("$[0].proximaCuota.numero").value(2))
                .andExpect(jsonPath("$[0].proximaCuota.fechaVencimiento").value("2027-02-17"))
                .andExpect(content().string(containsString("\"monto\":10000000.00")))
                .andExpect(content().string(containsString("\"cuotaMensual\":936496.68")))
                .andExpect(content().string(containsString("\"valor\":936496.68")));
    }

    @Test
    @DisplayName("200: un crédito pagado tiene proximaCuota nula y saldo 0.00")
    void creditoPagadoSinProximaCuota() throws Exception {
        Credito credito = credito();
        for (int numero = 1; numero <= 12; numero++) {
            credito.aplicarPago(numero, DESEMBOLSO.plusSeconds(numero));
        }
        when(listarMios.listar(CLIENTE)).thenReturn(List.of(credito));

        mvc.perform(get("/api/creditos").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].estado").value("PAGADO"))
                .andExpect(jsonPath("$[0].proximaCuota").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(content().string(containsString("\"saldoPendiente\":0.00")));
    }

    @Test
    @DisplayName("200: detalle del crédito con el calendario completo de cuotas")
    void detalle() throws Exception {
        when(obtener.obtener(new CreditoId(CREDITO_ID), CLIENTE)).thenReturn(credito());

        mvc.perform(get("/api/creditos/{id}", CREDITO_ID).with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$.tasaEfectivaAnual").value(24.5))
                .andExpect(jsonPath("$.cuotas.length()").value(12))
                .andExpect(jsonPath("$.cuotas[0].numero").value(1))
                .andExpect(jsonPath("$.cuotas[0].fechaVencimiento").value("2027-01-17"))
                .andExpect(jsonPath("$.cuotas[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cuotas[0].pagadaEn").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(content().string(containsString("\"tasaEfectivaAnual\":24.50")))
                .andExpect(content().string(containsString("\"saldoPendiente\":10000000.00")));
    }

    @Test
    @DisplayName("200: página de movimientos con siguienteCursor")
    void movimientos() throws Exception {
        Movimiento pago = new Movimiento(UUID.randomUUID(), TipoMovimiento.PAGO, Dinero.pesos(936_497),
                Dinero.pesos(9_500_000), DESEMBOLSO.plusSeconds(60), 1);
        Movimiento desembolso = new Movimiento(UUID.randomUUID(), TipoMovimiento.DESEMBOLSO, Dinero.pesos(10_000_000),
                Dinero.pesos(10_000_000), DESEMBOLSO, null);
        when(listarMovimientos.listar(new CreditoId(CREDITO_ID), CLIENTE, null, 20))
                .thenReturn(new PaginaMovimientos(List.of(pago, desembolso), DESEMBOLSO));

        mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].tipo").value("PAGO"))
                .andExpect(jsonPath("$.items[0].numeroCuota").value(1))
                .andExpect(jsonPath("$.items[1].numeroCuota").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.siguienteCursor").value("2026-12-17T10:00:00Z"))
                .andExpect(content().string(containsString("\"saldoDespues\":9500000.00")));
    }

    @Test
    @DisplayName("200: el cursor antesDe y el límite llegan al caso de uso; sin más páginas el cursor es nulo")
    void movimientosConCursor() throws Exception {
        Instant cursor = Instant.parse("2026-12-17T10:00:00.123456Z");
        when(listarMovimientos.listar(new CreditoId(CREDITO_ID), CLIENTE, cursor, 5))
                .thenReturn(new PaginaMovimientos(List.of(), null));

        mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).param("antesDe", cursor.toString())
                        .param("limite", "5").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.siguienteCursor").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    @DisplayName("200: el pago devuelve PagoResponse; los montos salen con 2 decimales exactos en el JSON crudo")
    void pagaUnaCuota() throws Exception {
        Instant pagadoEn = DESEMBOLSO.plusSeconds(90);
        when(pagar.pagar(new CreditoId(CREDITO_ID), CLIENTE, 1, "llave-1")).thenReturn(new PagoRealizado(
                new CreditoId(CREDITO_ID), 1, new Dinero(new BigDecimal("291234.50")),
                new Dinero(new BigDecimal("5000000")), EstadoCredito.VIGENTE, pagadoEn));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "llave-1")
                        .with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditoId").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$.numeroCuota").value(1))
                .andExpect(jsonPath("$.estadoCredito").value("VIGENTE"))
                .andExpect(jsonPath("$.pagadoEn").value("2026-12-17T10:01:30Z"))
                // Texto crudo: 291234.50 (no 291234.5 ni 2.912345E+5) y 5000000.00 (no 5000000 ni 5.0E+6).
                .andExpect(content().string(containsString("\"valor\":291234.50")))
                .andExpect(content().string(containsString("\"saldoPendiente\":5000000.00")))
                .andExpect(content().string(not(containsString("E+"))));
    }

    @Test
    @DisplayName("todos los montos de una respuesta tienen exactamente 2 decimales (lista, detalle y movimientos)")
    void todosLosMontosTienenDosDecimales() throws Exception {
        Credito credito = credito();
        credito.aplicarPago(1, DESEMBOLSO.plusSeconds(1));
        when(listarMios.listar(CLIENTE)).thenReturn(List.of(credito));
        when(obtener.obtener(new CreditoId(CREDITO_ID), CLIENTE)).thenReturn(credito);

        String patron = "(?s)^(?!.*\"(monto|saldoPendiente|cuotaMensual|valor|capital|interes)\":\\d+(\\.\\d)?[,}]).*$";
        mvc.perform(get("/api/creditos").with(cliente()))
                .andExpect(content().string(matchesPattern(patron)));
        mvc.perform(get("/api/creditos/{id}", CREDITO_ID).with(cliente()))
                .andExpect(content().string(matchesPattern(patron)));
    }

    // ---- Pago en línea ----

    @Test
    @DisplayName("200: iniciar el pago en línea devuelve el intento y la URL de pago; el nombre sale del claim del token")
    void iniciaElPagoEnLinea() throws Exception {
        IntentoPagoId intento = IntentoPagoId.nuevo();
        when(iniciarPagoEnLinea.iniciar(new CreditoId(CREDITO_ID), CLIENTE, "Ana Pérez", 1)).thenReturn(
                new PagoEnLinea(intento, new CreditoId(CREDITO_ID), 1, new Dinero(new BigDecimal("936496.68")),
                        EstadoIntentoPago.PENDIENTE, "https://sandbox-api.openpay.co/pay/trx1", null));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(clienteConNombre()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intentoId").value(intento.toString()))
                .andExpect(jsonPath("$.creditoId").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$.numeroCuota").value(1))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.urlPago").value("https://sandbox-api.openpay.co/pay/trx1"))
                .andExpect(jsonPath("$.motivo").value(nullValue()))
                .andExpect(content().string(containsString("\"valor\":936496.68")));
    }

    @Test
    @DisplayName("200: un token sin claim nombre llega al caso de uso con nombre nulo")
    void sinNombreEnElToken() throws Exception {
        when(iniciarPagoEnLinea.iniciar(any(), any(), isNull(), anyInt())).thenReturn(
                new PagoEnLinea(IntentoPagoId.nuevo(), new CreditoId(CREDITO_ID), 1, Dinero.pesos(1),
                        EstadoIntentoPago.PENDIENTE, "https://pago", null));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("409 PAGO_EN_LINEA_DESHABILITADO: el modo activo es el simulado")
    void pagoEnLineaDeshabilitado() throws Exception {
        when(iniciarPagoEnLinea.iniciar(any(), any(), any(), anyInt())).thenThrow(new ConflictoDeEstadoException(
                CodigoError.PAGO_EN_LINEA_DESHABILITADO, "El pago en línea no está habilitado"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PAGO_EN_LINEA_DESHABILITADO"));
    }

    @Test
    @DisplayName("503 PASARELA_NO_DISPONIBLE: la pasarela falló; el cuerpo no trae detalles del proveedor")
    void pasarelaNoDisponible() throws Exception {
        when(iniciarPagoEnLinea.iniciar(any(), any(), any(), anyInt())).thenThrow(new PasarelaNoDisponibleException());

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("PASARELA_NO_DISPONIBLE"))
                .andExpect(jsonPath("$.mensaje").value(PasarelaNoDisponibleException.MENSAJE))
                .andExpect(jsonPath("$.detalles").isEmpty());
    }

    @Test
    @DisplayName("404, 409 y 422 del dominio llegan intactos desde el pago en línea")
    void erroresDeDominioEnPagoEnLinea() throws Exception {
        when(iniciarPagoEnLinea.iniciar(any(), any(), any(), eq(1))).thenThrow(
                RecursoNoEncontradoException.credito(new CreditoId(CREDITO_ID)));
        when(iniciarPagoEnLinea.iniciar(any(), any(), any(), eq(2))).thenThrow(new ConflictoDeEstadoException(
                CodigoError.PAGO_EN_CURSO, "Ya hay un pago en curso"));
        when(iniciarPagoEnLinea.iniciar(any(), any(), any(), eq(3))).thenThrow(new ReglaDeNegocioException(
                CodigoError.CUOTA_FUERA_DE_ORDEN, "Las cuotas se pagan en orden"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"));
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 2).with(cliente()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("PAGO_EN_CURSO"));
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 3).with(cliente()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.codigo").value("CUOTA_FUERA_DE_ORDEN"));
    }

    @Test
    @DisplayName("403: un analista no puede iniciar un pago en línea ni consultar la pasarela")
    void analistaNoPagaEnLinea() throws Exception {
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1).with(analista()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        mvc.perform(get("/api/creditos/pagos/pasarela").with(analista()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", UUID.randomUUID()).with(analista()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(iniciarPagoEnLinea, confirmarPagoEnLinea);
    }

    // ---- Confirmación del pago en línea ----

    @Test
    @DisplayName("200: confirmar un pago aprobado devuelve el intento sin URL de pago; el cliente sale del token")
    void confirmaElPago() throws Exception {
        IntentoPagoId intento = IntentoPagoId.nuevo();
        when(confirmarPagoEnLinea.confirmar(intento, CLIENTE)).thenReturn(
                new PagoEnLinea(intento, new CreditoId(CREDITO_ID), 1, new Dinero(new BigDecimal("936496.68")),
                        EstadoIntentoPago.APROBADO, null, null));

        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", intento.valor()).with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intentoId").value(intento.toString()))
                .andExpect(jsonPath("$.creditoId").value(CREDITO_ID.toString()))
                .andExpect(jsonPath("$.numeroCuota").value(1))
                .andExpect(jsonPath("$.estado").value("APROBADO"))
                .andExpect(jsonPath("$.urlPago").value(nullValue()))
                .andExpect(jsonPath("$.motivo").value(nullValue()))
                .andExpect(content().string(containsString("\"valor\":936496.68")));
    }

    @Test
    @DisplayName("200: un intento rechazado trae el motivo")
    void confirmaUnRechazo() throws Exception {
        IntentoPagoId intento = IntentoPagoId.nuevo();
        when(confirmarPagoEnLinea.confirmar(intento, CLIENTE)).thenReturn(
                new PagoEnLinea(intento, new CreditoId(CREDITO_ID), 1, Dinero.pesos(1), EstadoIntentoPago.RECHAZADO,
                        null, "Fondos insuficientes"));

        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", intento.valor()).with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.motivo").value("Fondos insuficientes"));
    }

    @Test
    @DisplayName("404, 409 y 503 llegan intactos desde la confirmación; un identificador mal formado es 400")
    void erroresEnLaConfirmacion() throws Exception {
        IntentoPagoId ajeno = IntentoPagoId.nuevo();
        IntentoPagoId deshabilitado = IntentoPagoId.nuevo();
        IntentoPagoId caido = IntentoPagoId.nuevo();
        when(confirmarPagoEnLinea.confirmar(ajeno, CLIENTE)).thenThrow(RecursoNoEncontradoException.intentoPago(ajeno));
        when(confirmarPagoEnLinea.confirmar(deshabilitado, CLIENTE)).thenThrow(new ConflictoDeEstadoException(
                CodigoError.PAGO_EN_LINEA_DESHABILITADO, "El pago en línea no está habilitado"));
        when(confirmarPagoEnLinea.confirmar(caido, CLIENTE)).thenThrow(new PasarelaNoDisponibleException());

        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", ajeno.valor()).with(cliente()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"));
        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", deshabilitado.valor()).with(cliente()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("PAGO_EN_LINEA_DESHABILITADO"));
        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", caido.valor()).with(cliente()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("PASARELA_NO_DISPONIBLE"));
        mvc.perform(post("/api/creditos/pagos/intentos/{id}/confirmacion", "no-es-un-uuid").with(cliente()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("401: sin token no se puede iniciar un pago en línea")
    void pagoEnLineaSinToken() throws Exception {
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago-en-linea", CREDITO_ID, 1))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("200: GET /api/creditos/pagos/pasarela informa el modo activo en minúsculas")
    void consultaLaPasarela() throws Exception {
        when(pagos.pasarela()).thenReturn(TipoPasarela.OPENPAY);
        mvc.perform(get("/api/creditos/pagos/pasarela").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasarela").value("openpay"));

        when(pagos.pasarela()).thenReturn(TipoPasarela.SIMULADA);
        mvc.perform(get("/api/creditos/pagos/pasarela").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasarela").value("simulada"));
    }

    @Test
    @DisplayName("200: GET /api/creditos/pagos/pasarela trae tarjetas nulo si no están disponibles, y los datos públicos si lo están")
    void consultaLaPasarelaConTarjetas() throws Exception {
        when(pagos.pasarela()).thenReturn(TipoPasarela.OPENPAY);
        // Sin llave pública (el doble responde disponible=false): el campo viaja, pero nulo.
        mvc.perform(get("/api/creditos/pagos/pasarela").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tarjetas").value(nullValue()));

        when(tarjetas.disponible()).thenReturn(true);
        when(tarjetas.merchantId()).thenReturn("mprueba");
        when(tarjetas.llavePublica()).thenReturn("pk_prueba");
        when(tarjetas.sandbox()).thenReturn(true);
        mvc.perform(get("/api/creditos/pagos/pasarela").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasarela").value("openpay"))
                .andExpect(jsonPath("$.tarjetas.merchantId").value("mprueba"))
                .andExpect(jsonPath("$.tarjetas.llavePublica").value("pk_prueba"))
                .andExpect(jsonPath("$.tarjetas.sandbox").value(true))
                // Solo estos tres datos: nada más sale hacia el navegador.
                .andExpect(jsonPath("$.tarjetas.length()").value(3));
    }

    // ---- 400: formato ----

    @Test
    @DisplayName("400 DATOS_INVALIDOS: falta el encabezado Idempotency-Key")
    void sinLlaveDeIdempotencia() throws Exception {
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles.length()").value(1));
        verifyNoInteractions(pagar);
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: Idempotency-Key en blanco")
    void llaveEnBlanco() throws Exception {
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "   ")
                        .with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        verifyNoInteractions(pagar);
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: Idempotency-Key de más de 100 caracteres")
    void llaveDemasiadoLarga() throws Exception {
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1)
                        .header("Idempotency-Key", "k".repeat(101)).with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        verifyNoInteractions(pagar);
    }

    @Test
    @DisplayName("200: una llave de exactamente 100 caracteres es válida")
    void llaveDeCienCaracteres() throws Exception {
        String llave = "k".repeat(100);
        when(pagar.pagar(any(), any(), anyInt(), eq(llave))).thenReturn(new PagoRealizado(new CreditoId(CREDITO_ID), 1,
                Dinero.pesos(1), Dinero.pesos(1), EstadoCredito.VIGENTE, DESEMBOLSO));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", llave)
                        .with(cliente()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: el límite debe estar entre 1 y 100")
    void limiteFueraDeRango() throws Exception {
        for (String limite : new String[] {"0", "101", "-3"}) {
            mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).param("limite", limite).with(cliente()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        }
        verifyNoInteractions(listarMovimientos);
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: antesDe no es un instante ISO-8601, el límite no es un número o el id no es un UUID")
    void parametrosMalFormados() throws Exception {
        mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).param("antesDe", "ayer").with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).param("limite", "muchos").with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        mvc.perform(get("/api/creditos/{id}", "no-es-uuid").with(cliente()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    // ---- 401 y 403 ----

    @Test
    @DisplayName("401 NO_AUTENTICADO: sin token")
    void sinToken() throws Exception {
        mvc.perform(get("/api/creditos"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles").isEmpty());
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: un analista no puede usar los endpoints de cartera")
    void analistaNoAccede() throws Exception {
        mvc.perform(get("/api/creditos").with(analista()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "k")
                        .with(analista()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(listarMios, pagar);
    }

    // ---- 404, 405, 406, 415 ----

    @Test
    @DisplayName("404 CREDITO_NO_ENCONTRADO: el crédito es de otro cliente o no existe")
    void creditoAjeno() throws Exception {
        when(obtener.obtener(any(), any())).thenThrow(RecursoNoEncontradoException.credito(new CreditoId(CREDITO_ID)));
        when(listarMovimientos.listar(any(), any(), isNull(), anyInt()))
                .thenThrow(RecursoNoEncontradoException.credito(new CreditoId(CREDITO_ID)));
        when(pagar.pagar(any(), any(), anyInt(), anyString()))
                .thenThrow(RecursoNoEncontradoException.credito(new CreditoId(CREDITO_ID)));

        mvc.perform(get("/api/creditos/{id}", CREDITO_ID).with(cliente()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        mvc.perform(get("/api/creditos/{id}/movimientos", CREDITO_ID).with(cliente()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"));
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "k")
                        .with(cliente()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("CREDITO_NO_ENCONTRADO"));
    }

    @Test
    @DisplayName("404 CUOTA_NO_ENCONTRADA: la cuota no existe")
    void cuotaInexistente() throws Exception {
        when(pagar.pagar(any(), any(), eq(99), anyString())).thenThrow(RecursoNoEncontradoException.cuota(99));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 99).header("Idempotency-Key", "k")
                        .with(cliente()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("CUOTA_NO_ENCONTRADA"));
    }

    @Test
    @DisplayName("404 RECURSO_NO_ENCONTRADO: ruta inexistente bajo /api/creditos (con token)")
    void rutaInexistente() throws Exception {
        mvc.perform(get("/api/creditos/{id}/no-existe", CREDITO_ID).with(cliente()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"));
    }

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: método HTTP no soportado, con el encabezado Allow de Spring")
    void metodoNoPermitido() throws Exception {
        mvc.perform(delete("/api/creditos/{id}", CREDITO_ID).with(cliente()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")))
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        mvc.perform(get("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).with(cliente()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
    }

    @Test
    @DisplayName("406 TIPO_DE_RESPUESTA_NO_SOPORTADO: el cliente solo acepta un formato que la API no produce")
    void tipoDeRespuestaNoAceptable() throws Exception {
        when(listarMios.listar(CLIENTE)).thenReturn(List.of());

        mvc.perform(get("/api/creditos").accept(MediaType.APPLICATION_XML).with(cliente()))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_RESPUESTA_NO_SOPORTADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
    }

    @Test
    @DisplayName("415 TIPO_DE_CONTENIDO_NO_SOPORTADO: el cuerpo no es application/json")
    void tipoDeContenidoNoSoportado() throws Exception {
        mvc.perform(post("/api/creditos/prueba-contenido").contentType(MediaType.TEXT_PLAIN).content("hola")
                        .with(cliente()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_CONTENIDO_NO_SOPORTADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
    }

    // ---- 409, 422, 500 ----

    @Test
    @DisplayName("409 PAGO_DUPLICADO: la llave de idempotencia ya se usó")
    void pagoDuplicado() throws Exception {
        when(pagar.pagar(any(), any(), anyInt(), eq("repetida"))).thenThrow(
                new ConflictoDeEstadoException(CodigoError.PAGO_DUPLICADO, "Ya se procesó una petición con esta llave"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1)
                        .header("Idempotency-Key", "repetida").with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PAGO_DUPLICADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles").isEmpty());
    }

    @Test
    @DisplayName("409 CUOTA_YA_PAGADA y ESTADO_INVALIDO")
    void conflictosDeEstado() throws Exception {
        when(pagar.pagar(any(), any(), eq(1), anyString())).thenThrow(
                new ConflictoDeEstadoException(CodigoError.CUOTA_YA_PAGADA, "La cuota 1 ya fue pagada"));
        when(pagar.pagar(any(), any(), eq(2), anyString())).thenThrow(
                new ConflictoDeEstadoException(CodigoError.ESTADO_INVALIDO, "El crédito ya está pagado por completo"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "a")
                        .with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CUOTA_YA_PAGADA"));
        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 2).header("Idempotency-Key", "b")
                        .with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INVALIDO"));
    }

    @Test
    @DisplayName("409 CONFLICTO_CONCURRENCIA: bloqueo optimista")
    void conflictoDeConcurrencia() throws Exception {
        when(pagar.pagar(any(), any(), anyInt(), anyString()))
                .thenThrow(new OptimisticLockingFailureException("versión desactualizada"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 1).header("Idempotency-Key", "c")
                        .with(cliente()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLICTO_CONCURRENCIA"));
    }

    @Test
    @DisplayName("422 CUOTA_FUERA_DE_ORDEN: hay una cuota anterior pendiente")
    void cuotaFueraDeOrden() throws Exception {
        when(pagar.pagar(any(), any(), eq(3), anyString())).thenThrow(new ReglaDeNegocioException(
                CodigoError.CUOTA_FUERA_DE_ORDEN, "Las cuotas se pagan en orden: primero debe pagar la cuota 2"));

        mvc.perform(post("/api/creditos/{id}/cuotas/{numero}/pago", CREDITO_ID, 3).header("Idempotency-Key", "d")
                        .with(cliente()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.codigo").value("CUOTA_FUERA_DE_ORDEN"))
                .andExpect(jsonPath("$.mensaje").value(containsString("cuota 2")));
    }

    @Test
    @DisplayName("500 ERROR_INTERNO: un fallo inesperado no filtra detalles internos")
    void errorInesperado() throws Exception {
        when(listarMios.listar(any())).thenThrow(new IllegalStateException("clave secreta de la base: abc123"));

        mvc.perform(get("/api/creditos").with(cliente()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO"))
                .andExpect(jsonPath("$.mensaje").value("Ocurrió un error inesperado"))
                .andExpect(content().string(not(containsString("abc123"))))
                .andExpect(content().string(not(containsString("at co.crediya"))));
        verify(listarMios).listar(CLIENTE);
    }
}
