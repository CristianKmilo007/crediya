package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.out.PasarelaNoDisponibleException;
import co.crediya.cartera.domain.ConflictoDeEstadoException;
import co.crediya.cartera.domain.RecursoNoEncontradoException;
import co.crediya.cartera.domain.ReglaDeNegocioException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduce cada excepción a una respuesta HTTP con el formato {@link ErrorRespuesta}.
 *
 * <p>{@code @RestControllerAdvice} es el equivalente a un filtro de excepciones global de NestJS
 * ({@code @Catch()} + {@code ExceptionFilter}): los controladores y los casos de uso solo lanzan
 * excepciones y este es el único lugar que decide el código HTTP.
 *
 * <p>Extiende {@link ResponseEntityExceptionHandler}, la clase base de Spring que ya conoce todas las excepciones
 * "con estado HTTP propio" ({@code ErrorResponse}): método no permitido (405), tipo de respuesta no aceptable (406),
 * tipo de contenido no soportado (415), encabezado o parámetro faltante, cuerpo ilegible, validación fallida (400),
 * ruta inexistente (404). Cada una conserva SU estado; aquí solo se reemplaza el cuerpo por el formato de CrediYa.
 * Sin esta base, un {@code @ExceptionHandler(Exception.class)} las convertiría a todas en 500.
 *
 * <p>Mapa de estados (igual en todos los servicios): 400 formato inválido, 404 no existe, 405 método no permitido,
 * 406 tipo de respuesta no soportado, 409 conflicto de estado o de concurrencia, 415 tipo de contenido no soportado,
 * 422 regla de negocio violada, 500 error inesperado (SOLO para lo que nadie previó), 503 pasarela de pagos no disponible. Los errores 401 y 403 los
 * producen los manejadores de Spring Security (ver {@code ManejadoresSeguridad}) porque ocurren antes de llegar a un
 * controlador.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    // ---- Errores de negocio: el código viene del dominio ----

    @ExceptionHandler(ReglaDeNegocioException.class)
    ResponseEntity<ErrorRespuesta> reglaDeNegocio(ReglaDeNegocioException e) {
        return responder(HttpStatus.UNPROCESSABLE_CONTENT, e.codigo().name(), e.getMessage(), List.of());
    }

    @ExceptionHandler(ConflictoDeEstadoException.class)
    ResponseEntity<ErrorRespuesta> conflictoDeEstado(ConflictoDeEstadoException e) {
        return responder(HttpStatus.CONFLICT, e.codigo().name(), e.getMessage(), List.of());
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    ResponseEntity<ErrorRespuesta> noEncontrado(RecursoNoEncontradoException e) {
        return responder(HttpStatus.NOT_FOUND, e.codigo().name(), e.getMessage(), List.of());
    }

    /**
     * La pasarela de pagos no respondió o devolvió un error: 503, para que el cliente sepa que puede reintentar. El
     * mensaje es fijo y no incluye detalles del proveedor (esos quedan en el registro del servidor).
     */
    @ExceptionHandler(PasarelaNoDisponibleException.class)
    ResponseEntity<ErrorRespuesta> pasarelaNoDisponible(PasarelaNoDisponibleException e) {
        return responder(HttpStatus.SERVICE_UNAVAILABLE, e.codigo().name(), e.getMessage(), List.of());
    }

    /** Dos transacciones modificaron el mismo crédito a la vez (bloqueo optimista de JPA). */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ErrorRespuesta> conflictoDeConcurrencia(OptimisticLockingFailureException e) {
        return responder(HttpStatus.CONFLICT, "CONFLICTO_CONCURRENCIA",
                "El crédito fue modificado por otra operación al mismo tiempo. Vuelva a consultarlo e intente de nuevo.",
                List.of());
    }

    /**
     * Si una excepción de seguridad llegara a un controlador, el manejador genérico de abajo la
     * convertiría en 500. Se devuelve 403 como en el resto de la API.
     */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorRespuesta> accesoDenegado(AccessDeniedException e) {
        return responder(HttpStatus.FORBIDDEN, "ACCESO_DENEGADO", "No tiene permiso para realizar esta operación",
                List.of());
    }

    // ---- Cualquier otro error: 500 sin detalles internos ----

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorRespuesta> inesperado(Exception e) {
        // El detalle completo va solo al registro del servidor; el cliente recibe un mensaje genérico.
        LOG.error("Error inesperado", e);
        return responder(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Ocurrió un error inesperado", List.of());
    }

    // ---- Excepciones con estado HTTP propio de Spring: se conserva el estado, se cambia el cuerpo ----

    /**
     * Punto único por el que pasan todas las excepciones que {@link ResponseEntityExceptionHandler} maneja.
     * Recibe el estado que Spring eligió (405, 406, 415, 400, 404...) y aquí se le pone el cuerpo de CrediYa.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus estado = HttpStatus.valueOf(statusCode.value());
        if (estado.is5xxServerError()) {
            LOG.error("Error de infraestructura web", ex);
        }
        ErrorRespuesta cuerpo = switch (estado) {
            case NOT_FOUND -> ErrorRespuesta.de("RECURSO_NO_ENCONTRADO", "La ruta solicitada no existe");
            case METHOD_NOT_ALLOWED -> ErrorRespuesta.de("METODO_NO_PERMITIDO",
                    "El método HTTP no está permitido en esta ruta");
            case NOT_ACCEPTABLE -> ErrorRespuesta.de("TIPO_DE_RESPUESTA_NO_SOPORTADO",
                    "El tipo de respuesta solicitado no está soportado; la API responde application/json");
            case UNSUPPORTED_MEDIA_TYPE -> ErrorRespuesta.de("TIPO_DE_CONTENIDO_NO_SOPORTADO",
                    "El tipo de contenido no está soportado; use application/json");
            default -> estado.is5xxServerError()
                    ? ErrorRespuesta.de("ERROR_INTERNO", "Ocurrió un error inesperado")
                    : ErrorRespuesta.de("DATOS_INVALIDOS", "Los datos enviados no son válidos", detallesDe(ex));
        };
        // El tipo de contenido se fija de forma explícita: si el cliente pidió "Accept: text/xml" (caso 406), Spring
        // no encontraría cómo escribir el cuerpo de error en XML y fallaría otra vez.
        HttpHeaders respuesta = new HttpHeaders();
        if (headers != null) {
            respuesta.putAll(headers);
        }
        respuesta.setContentType(MediaType.APPLICATION_JSON);
        return ResponseEntity.status(statusCode).headers(respuesta).body(cuerpo);
    }

    /** Lista de problemas concretos para los errores 400: qué campo o parámetro falló y por qué. */
    private static List<String> detallesDe(Exception ex) {
        return switch (ex) {
            case HandlerMethodValidationException e -> e.getAllErrors().stream()
                    .map(error -> error.getDefaultMessage()).toList();
            case BindException e -> e.getBindingResult().getAllErrors().stream()
                    .map(error -> error instanceof FieldError campo
                            ? campo.getField() + ": " + campo.getDefaultMessage()
                            : error.getDefaultMessage())
                    .toList();
            case MissingRequestHeaderException e -> List.of(e.getHeaderName() + ": es obligatorio");
            case MissingServletRequestParameterException e -> List.of(e.getParameterName() + ": es obligatorio");
            case TypeMismatchException e -> List.of(e.getPropertyName() + ": valor no válido");
            default -> List.of("Revise la sintaxis y los tipos de los campos");
        };
    }

    private static ResponseEntity<ErrorRespuesta> responder(HttpStatus estado, String codigo, String mensaje,
                                                            List<String> detalles) {
        return ResponseEntity.status(estado).contentType(MediaType.APPLICATION_JSON)
                .body(ErrorRespuesta.de(codigo, mensaje, detalles));
    }
}
