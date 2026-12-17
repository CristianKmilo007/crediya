package co.crediya.solicitudes.infrastructure.adapter.in.web;

import co.crediya.solicitudes.domain.ConflictoDeEstadoException;
import co.crediya.solicitudes.domain.RecursoNoEncontradoException;
import co.crediya.solicitudes.domain.ReglaDeNegocioException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Traduce cada excepción a una respuesta HTTP con el formato {@link ErrorRespuesta}.
 *
 * <p>{@code @RestControllerAdvice} es el equivalente a un filtro de excepciones global de NestJS
 * ({@code @Catch()} + {@code ExceptionFilter}): los controladores y los casos de uso solo lanzan
 * excepciones y este es el único lugar que decide el código HTTP.
 *
 * <p>Mapa de estados (igual en todos los servicios): 400 formato inválido, 404 no existe, 409 conflicto
 * de estado o de concurrencia, 422 regla de negocio violada, 500 error inesperado. Los errores 401 y 403
 * los producen los manejadores de Spring Security (ver {@code ManejadoresSeguridad}) porque ocurren antes
 * de llegar a un controlador.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    // ---- Errores de negocio: el código viene del dominio ----

    @ExceptionHandler(ReglaDeNegocioException.class)
    ResponseEntity<ErrorRespuesta> reglaDeNegocio(ReglaDeNegocioException e) {
        return responder(HttpStatus.UNPROCESSABLE_ENTITY, e.codigo().name(), e.getMessage());
    }

    @ExceptionHandler(ConflictoDeEstadoException.class)
    ResponseEntity<ErrorRespuesta> conflictoDeEstado(ConflictoDeEstadoException e) {
        return responder(HttpStatus.CONFLICT, e.codigo().name(), e.getMessage());
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    ResponseEntity<ErrorRespuesta> noEncontrado(RecursoNoEncontradoException e) {
        return responder(HttpStatus.NOT_FOUND, e.codigo().name(), e.getMessage());
    }

    /** Dos transacciones modificaron la misma fila a la vez (bloqueo optimista de JPA). */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ErrorRespuesta> conflictoDeConcurrencia(OptimisticLockingFailureException e) {
        return responder(HttpStatus.CONFLICT, "CONFLICTO_CONCURRENCIA",
                "La solicitud fue modificada por otra operación al mismo tiempo. Vuelva a consultarla e intente de nuevo.");
    }

    // ---- Errores de formato de la petición: 400 DATOS_INVALIDOS ----

    /** Falla la validación de Bean Validation (@Valid) en un cuerpo JSON o en parámetros de consulta. */
    @ExceptionHandler(BindException.class)
    ResponseEntity<ErrorRespuesta> datosInvalidos(BindException e) {
        List<String> detalles = e.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError campo
                        ? campo.getField() + ": " + campo.getDefaultMessage()
                        : error.getDefaultMessage())
                .toList();
        return responder(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "Los datos enviados no son válidos", detalles);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ErrorRespuesta> validacionDeParametros(HandlerMethodValidationException e) {
        List<String> detalles = e.getAllErrors().stream().map(error -> error.getDefaultMessage()).toList();
        return responder(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "Los datos enviados no son válidos", detalles);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorRespuesta> cuerpoIlegible(HttpMessageNotReadableException e) {
        return responder(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "El cuerpo de la petición no es un JSON válido",
                List.of("Revise la sintaxis y los tipos de los campos"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorRespuesta> tipoIncorrecto(MethodArgumentTypeMismatchException e) {
        return responder(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "Los datos enviados no son válidos",
                List.of(e.getName() + ": valor no válido"));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ErrorRespuesta> parametroFaltante(MissingServletRequestParameterException e) {
        return responder(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "Los datos enviados no son válidos",
                List.of(e.getParameterName() + ": es obligatorio"));
    }

    // ---- Otros errores HTTP del propio Spring ----

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorRespuesta> rutaInexistente(NoResourceFoundException e) {
        return responder(HttpStatus.NOT_FOUND, "RECURSO_NO_ENCONTRADO", "La ruta solicitada no existe");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorRespuesta> metodoNoPermitido(HttpRequestMethodNotSupportedException e) {
        return responder(HttpStatus.METHOD_NOT_ALLOWED, "METODO_NO_PERMITIDO", "El método HTTP no está permitido en esta ruta");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorRespuesta> tipoDeContenido(HttpMediaTypeNotSupportedException e) {
        return responder(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "TIPO_DE_CONTENIDO_NO_SOPORTADO",
                "El tipo de contenido no está soportado; use application/json");
    }

    /**
     * Si una excepción de seguridad llegara a un controlador, el manejador genérico de abajo la
     * convertiría en 500. Se devuelve 403 como en el resto de la API.
     */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorRespuesta> accesoDenegado(AccessDeniedException e) {
        return responder(HttpStatus.FORBIDDEN, "ACCESO_DENEGADO", "No tiene permiso para realizar esta operación");
    }

    // ---- Cualquier otro error: 500 sin detalles internos ----

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorRespuesta> inesperado(Exception e) {
        // El detalle completo va solo al registro del servidor; el cliente recibe un mensaje genérico.
        LOG.error("Error inesperado", e);
        return responder(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Ocurrió un error inesperado");
    }

    private static ResponseEntity<ErrorRespuesta> responder(HttpStatus estado, String codigo, String mensaje) {
        return ResponseEntity.status(estado).body(ErrorRespuesta.de(codigo, mensaje));
    }

    private static ResponseEntity<ErrorRespuesta> responder(HttpStatus estado, String codigo, String mensaje,
                                                            List<String> detalles) {
        return ResponseEntity.status(estado).body(ErrorRespuesta.de(codigo, mensaje, detalles));
    }
}
