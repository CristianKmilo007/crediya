package co.crediya.solicitudes.infrastructure.adapter.in.web;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.crediya.solicitudes.application.port.in.AprobarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.ListarMisSolicitudesUseCase;
import co.crediya.solicitudes.application.port.in.ListarSolicitudesPorEstadoUseCase;
import co.crediya.solicitudes.application.port.in.RadicarSolicitudUseCase;
import co.crediya.solicitudes.application.port.in.RechazarSolicitudUseCase;
import co.crediya.solicitudes.domain.ClienteId;
import co.crediya.solicitudes.domain.CodigoError;
import co.crediya.solicitudes.domain.ConflictoDeEstadoException;
import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.EstadoSolicitud;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.RecursoNoEncontradoException;
import co.crediya.solicitudes.domain.ReglaDeNegocioException;
import co.crediya.solicitudes.domain.Solicitud;
import co.crediya.solicitudes.domain.SolicitudId;
import co.crediya.solicitudes.domain.TasaInteres;
import co.crediya.solicitudes.infrastructure.config.ConfiguracionWebDePrueba;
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

/**
 * Pruebas de la capa web de las solicitudes: caminos felices (200/201) y cada error de la API
 * (400, 401, 403, 404, 409, 422, 500) con la forma del cuerpo {@code {codigo, mensaje, detalles}}.
 *
 * <p>{@code jwt()} de spring-security-test coloca un token ya validado en la petición, sin firmar nada,
 * para probar los roles sin pasar por el login.
 */
@WebMvcTest(SolicitudController.class)
@Import(ConfiguracionWebDePrueba.class)
class SolicitudControllerTest {

    private static final Instant CREADA = Instant.parse("2026-12-17T10:00:00Z");
    private static final String CUERPO_VALIDO = """
            {"monto": 10000000, "plazoMeses": 12, "ingresosMensuales": 4000000}""";

    @Autowired
    MockMvc mvc;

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

    private static RequestPostProcessor cliente() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))
                .jwt(j -> j.subject("cliente1").claim("clienteId", "CLI-001"));
    }

    private static RequestPostProcessor analista() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ANALISTA")).jwt(j -> j.subject("analista1"));
    }

    private static Solicitud pendiente() {
        return Solicitud.radicar(SolicitudId.nuevo(), new ClienteId("CLI-001"), Dinero.pesos(10_000_000),
                new PlazoMeses(12), Dinero.pesos(4_000_000), TasaInteres.deTexto("24.50"), CREADA);
    }

    // ---- Caminos felices ----

    @Test
    @DisplayName("201: el cliente radica una solicitud; el clienteId sale del token")
    void radicaSolicitud() throws Exception {
        Solicitud solicitud = pendiente();
        when(radicar.radicar(any(), any(), any(), any())).thenReturn(solicitud);

        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(solicitud.id().toString()))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.clienteId").value("CLI-001"))
                .andExpect(jsonPath("$.plazoMeses").value(12))
                .andExpect(jsonPath("$.motivoRechazo").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"monto\":10000000.00")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"cuotaMensual\":936496.68")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"tasaEfectivaAnual\":24.50")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"creadaEn\":\"2026-12-17T10:00:00Z\"")));

        verify(radicar).radicar(eq(new ClienteId("CLI-001")), eq(Dinero.pesos(10_000_000)), eq(new PlazoMeses(12)),
                eq(Dinero.pesos(4_000_000)));
    }

    @Test
    @DisplayName("los montos de una solicitud salen con 2 decimales exactos en el JSON crudo, sin notación científica")
    void montosConDosDecimalesEnElTextoJson() throws Exception {
        // Valores con ceros y decimales al final: 291234.50 no debe salir como 291234.5 ni como 2.912345E+5.
        Solicitud solicitud = Solicitud.reconstituir(SolicitudId.nuevo(), new ClienteId("CLI-001"),
                Dinero.pesos(10_000_000), new PlazoMeses(12), Dinero.pesos(5_000_000), TasaInteres.deTexto("24.50"),
                new Dinero(new java.math.BigDecimal("291234.50")), CREADA, EstadoSolicitud.PENDIENTE, null, null);
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of(solicitud));

        mvc.perform(get("/api/solicitudes/mias").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"monto\":10000000.00")))
                .andExpect(content().string(containsString("\"ingresosMensuales\":5000000.00")))
                .andExpect(content().string(containsString("\"tasaEfectivaAnual\":24.50")))
                .andExpect(content().string(containsString("\"cuotaMensual\":291234.50")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("E+"))));
    }

    @Test
    @DisplayName("200: el cliente lista sus solicitudes")
    void listaMias() throws Exception {
        when(listarMias.listar(new ClienteId("CLI-001"))).thenReturn(List.of(pendiente()));

        mvc.perform(get("/api/solicitudes/mias").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].clienteId").value("CLI-001"));
    }

    @Test
    @DisplayName("200: el analista lista por estado, PENDIENTE por defecto")
    void listaPorEstado() throws Exception {
        when(listarPorEstado.listar(EstadoSolicitud.PENDIENTE)).thenReturn(List.of(pendiente()));

        mvc.perform(get("/api/solicitudes").with(analista()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"));
        verify(listarPorEstado).listar(EstadoSolicitud.PENDIENTE);
    }

    @Test
    @DisplayName("200: el analista filtra por un estado explícito")
    void listaPorEstadoExplicito() throws Exception {
        when(listarPorEstado.listar(EstadoSolicitud.APROBADA)).thenReturn(List.of());

        mvc.perform(get("/api/solicitudes").param("estado", "APROBADA").with(analista()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("200: el analista aprueba")
    void aprueba() throws Exception {
        Solicitud solicitud = pendiente();
        solicitud.aprobar(CREADA.plusSeconds(60));
        when(aprobar.aprobar(solicitud.id())).thenReturn(solicitud);

        mvc.perform(post("/api/solicitudes/{id}/aprobacion", solicitud.id()).with(analista()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("APROBADA"))
                .andExpect(jsonPath("$.resueltaEn").value("2026-12-17T10:01:00Z"));
    }

    @Test
    @DisplayName("200: el analista rechaza con motivo")
    void rechaza() throws Exception {
        Solicitud solicitud = pendiente();
        solicitud.rechazar("Documentos incompletos", CREADA.plusSeconds(60));
        when(rechazar.rechazar(solicitud.id(), "Documentos incompletos")).thenReturn(solicitud);

        mvc.perform(post("/api/solicitudes/{id}/rechazo", solicitud.id()).with(analista())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"Documentos incompletos\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADA"))
                .andExpect(jsonPath("$.motivoRechazo").value("Documentos incompletos"));
    }

    // ---- 400: formato ----

    @Test
    @DisplayName("400 DATOS_INVALIDOS: faltan campos obligatorios, con detalle por campo")
    void cuerpoSinCampos() throws Exception {
        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles.length()").value(3));
        verifyNoInteractions(radicar);
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: monto con más de dos decimales")
    void montoConTresDecimales() throws Exception {
        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monto\": 1000000.005, \"plazoMeses\": 12, \"ingresosMensuales\": 4000000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: JSON mal formado")
    void jsonMalFormado() throws Exception {
        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.APPLICATION_JSON).content("{monto:"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: el motivo del rechazo es obligatorio")
    void rechazoSinMotivo() throws Exception {
        mvc.perform(post("/api/solicitudes/{id}/rechazo", UUID.randomUUID()).with(analista())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        verifyNoInteractions(rechazar);
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: el identificador no es un UUID")
    void idNoEsUuid() throws Exception {
        mvc.perform(post("/api/solicitudes/{id}/aprobacion", "no-es-uuid").with(analista()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    @Test
    @DisplayName("400 DATOS_INVALIDOS: estado desconocido en el filtro")
    void estadoDesconocido() throws Exception {
        mvc.perform(get("/api/solicitudes").param("estado", "INVENTADO").with(analista()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
    }

    // ---- 401 y 403: seguridad ----

    @Test
    @DisplayName("401 NO_AUTENTICADO: sin token")
    void sinToken() throws Exception {
        mvc.perform(get("/api/solicitudes/mias"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty())
                .andExpect(jsonPath("$.detalles").isEmpty());
    }

    @Test
    @DisplayName("401 NO_AUTENTICADO: token inválido")
    void tokenInvalido() throws Exception {
        mvc.perform(get("/api/solicitudes/mias").header("Authorization", "Bearer esto.no.es.un.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: un cliente no puede aprobar")
    void clienteNoAprueba() throws Exception {
        mvc.perform(post("/api/solicitudes/{id}/aprobacion", UUID.randomUUID()).with(cliente()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        verifyNoInteractions(aprobar);
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: un analista no puede radicar ni listar las solicitudes de un cliente")
    void analistaNoRadica() throws Exception {
        mvc.perform(post("/api/solicitudes").with(analista()).contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        mvc.perform(get("/api/solicitudes/mias").with(analista()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: un cliente no puede ver la bandeja del analista")
    void clienteNoVeBandeja() throws Exception {
        mvc.perform(get("/api/solicitudes").with(cliente()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: un cliente no puede saltarse la bandeja del analista con HEAD")
    void clienteNoVeBandejaConHead() throws Exception {
        // Spring MVC atiende HEAD con el método del GET. Si la regla de seguridad solo cubriera GET, el HEAD de un
        // cliente llegaría al controlador, ejecutaría la consulta del analista y la respuesta revelaría el tamaño.
        when(listarPorEstado.listar(any())).thenReturn(List.of(pendiente()));

        mvc.perform(head("/api/solicitudes").with(cliente()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(listarPorEstado);
    }

    // ---- 404, 409, 422, 500: errores del dominio e inesperados ----

    @Test
    @DisplayName("404 SOLICITUD_NO_ENCONTRADA")
    void noExiste() throws Exception {
        UUID id = UUID.randomUUID();
        when(aprobar.aprobar(new SolicitudId(id))).thenThrow(RecursoNoEncontradoException.solicitud(new SolicitudId(id)));

        mvc.perform(post("/api/solicitudes/{id}/aprobacion", id).with(analista()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("SOLICITUD_NO_ENCONTRADA"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO: ruta inexistente bajo /api/solicitudes con token de cliente o analista (no 404)")
    void rutaInexistenteBajoSolicitudesConTokenEs403() throws Exception {
        // Seguridad deniega por defecto: no hay una regla general para /api/solicitudes/**, así que la petición
        // nunca llega a Spring MVC y no se revela qué rutas existen.
        mvc.perform(get("/api/solicitudes/no/existe").with(cliente()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        mvc.perform(get("/api/solicitudes/no/existe").with(analista()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO con token y 401 NO_AUTENTICADO sin él: un método que ninguna regla admite sobre /api/solicitudes (PUT, DELETE, PATCH)")
    void metodoSinReglaSobreLaColeccionEs403ConTokenY401SinToken() throws Exception {
        for (RequestPostProcessor quien : List.of(cliente(), analista())) {
            mvc.perform(put("/api/solicitudes").with(quien).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
            mvc.perform(delete("/api/solicitudes").with(quien))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
            mvc.perform(patch("/api/solicitudes").with(quien).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(put("/api/solicitudes").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        verifyNoInteractions(radicar, listarPorEstado);
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO con token y 401 sin él: HEAD sobre /api/solicitudes tampoco lo abre el analista (solo hay regla para GET y POST)")
    void headSobreLaColeccionEs403ConTokenY401SinToken() throws Exception {
        mvc.perform(head("/api/solicitudes").with(analista())).andExpect(status().isForbidden());
        mvc.perform(head("/api/solicitudes")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: método incorrecto con el rol correcto en /mias, /aprobacion y /rechazo")
    void metodoIncorrectoConElRolCorrectoEs405() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/solicitudes/mias").with(cliente()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
        mvc.perform(get("/api/solicitudes/{id}/aprobacion", id).with(analista()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
        mvc.perform(get("/api/solicitudes/{id}/rechazo", id).with(analista()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
        mvc.perform(delete("/api/solicitudes/{id}/rechazo", id).with(analista()))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("403 ACCESO_DENEGADO, no 405: el rol equivocado no se entera de qué métodos existen en /mias, /aprobacion y /rechazo")
    void rolEquivocadoEnRutasConRolEs403SeaCualSeaElMetodo() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(delete("/api/solicitudes/mias").with(analista())).andExpect(status().isForbidden());
        mvc.perform(get("/api/solicitudes/{id}/aprobacion", id).with(cliente())).andExpect(status().isForbidden());
        mvc.perform(post("/api/solicitudes/{id}/aprobacion", id).with(cliente())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/solicitudes/{id}/rechazo", id).with(cliente())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/solicitudes/mias")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("401 y 403, no 404: una ruta fuera de las reglas de seguridad (denyAll) nunca llega al controlador")
    void rutaFueraDeLasReglasSeDeniega() throws Exception {
        mvc.perform(get("/api/no-existe"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        mvc.perform(get("/api/no-existe").with(cliente()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        // Un rol conocido tampoco abre la puerta: denyAll no distingue roles.
        mvc.perform(get("/api/otra-cosa").with(analista()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("401 NO_AUTENTICADO: ruta inexistente bajo /api/solicitudes sin token")
    void rutaInexistenteBajoSolicitudesSinTokenEs401() throws Exception {
        mvc.perform(get("/api/solicitudes/no/existe"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @Test
    @DisplayName("405 METODO_NO_PERMITIDO: método no soportado en una ruta existente, con el encabezado Allow")
    void metodoNoPermitido() throws Exception {
        mvc.perform(delete("/api/solicitudes/mias").with(cliente()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")))
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        mvc.perform(get("/api/solicitudes/{id}/aprobacion", UUID.randomUUID()).with(analista()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"));
    }

    @Test
    @DisplayName("406 TIPO_DE_RESPUESTA_NO_SOPORTADO: el cliente solo acepta XML y la API responde JSON")
    void tipoDeRespuestaNoAceptable() throws Exception {
        when(listarMias.listar(any())).thenReturn(List.of());

        mvc.perform(get("/api/solicitudes/mias").accept(MediaType.APPLICATION_XML).with(cliente()))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_RESPUESTA_NO_SOPORTADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
    }

    @Test
    @DisplayName("415 TIPO_DE_CONTENIDO_NO_SOPORTADO: el cuerpo no es application/json")
    void tipoDeContenidoNoSoportado() throws Exception {
        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.TEXT_PLAIN).content("hola"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.codigo").value("TIPO_DE_CONTENIDO_NO_SOPORTADO"))
                .andExpect(jsonPath("$.mensaje").isNotEmpty());
        verifyNoInteractions(radicar);
    }

    @Test
    @DisplayName("409 ESTADO_INVALIDO: la solicitud ya fue resuelta")
    void estadoInvalido() throws Exception {
        UUID id = UUID.randomUUID();
        when(aprobar.aprobar(new SolicitudId(id))).thenThrow(
                new ConflictoDeEstadoException(CodigoError.ESTADO_INVALIDO, "No se puede aprobar una solicitud en estado RECHAZADA"));

        mvc.perform(post("/api/solicitudes/{id}/aprobacion", id).with(analista()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INVALIDO"));
    }

    @Test
    @DisplayName("409 CONFLICTO_CONCURRENCIA: bloqueo optimista")
    void conflictoDeConcurrencia() throws Exception {
        UUID id = UUID.randomUUID();
        when(aprobar.aprobar(new SolicitudId(id))).thenThrow(new OptimisticLockingFailureException("versión desactualizada"));

        mvc.perform(post("/api/solicitudes/{id}/aprobacion", id).with(analista()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLICTO_CONCURRENCIA"));
    }

    @Test
    @DisplayName("422 CAPACIDAD_DE_PAGO_INSUFICIENTE")
    void capacidadInsuficiente() throws Exception {
        UUID id = UUID.randomUUID();
        when(aprobar.aprobar(new SolicitudId(id))).thenThrow(new ReglaDeNegocioException(
                CodigoError.CAPACIDAD_DE_PAGO_INSUFICIENTE, "La cuota mensual supera el 30 % de los ingresos mensuales del cliente"));

        mvc.perform(post("/api/solicitudes/{id}/aprobacion", id).with(analista()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("CAPACIDAD_DE_PAGO_INSUFICIENTE"));
    }

    @Test
    @DisplayName("422 PLAZO_FUERA_DE_RANGO al radicar")
    void plazoFueraDeRango() throws Exception {
        when(radicar.radicar(any(), any(), any(), any())).thenThrow(
                new ReglaDeNegocioException(CodigoError.PLAZO_FUERA_DE_RANGO, "El plazo debe estar entre 6 y 60 meses"));

        mvc.perform(post("/api/solicitudes").with(cliente()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monto\": 10000000, \"plazoMeses\": 3, \"ingresosMensuales\": 4000000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("PLAZO_FUERA_DE_RANGO"));
    }

    @Test
    @DisplayName("500 ERROR_INTERNO: un fallo inesperado no filtra detalles internos")
    void errorInesperado() throws Exception {
        when(listarMias.listar(any())).thenThrow(new IllegalStateException("clave secreta de la base: abc123"));

        mvc.perform(get("/api/solicitudes/mias").with(cliente()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO"))
                .andExpect(jsonPath("$.mensaje").value("Ocurrió un error inesperado"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("abc123"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("at co.crediya"))));
    }
}
