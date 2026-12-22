import { HttpErrorResponse } from '@angular/common/http';

/** Códigos que el frontend genera por su cuenta (los demás los envía el backend). */
export const CODIGO_SIN_CONEXION = 'SIN_CONEXION';
export const CODIGO_ERROR_INTERNO = 'ERROR_INTERNO';
export const CODIGO_LIMITE_EXCEDIDO = 'LIMITE_EXCEDIDO';
export const CODIGO_CREDENCIALES_INVALIDAS = 'CREDENCIALES_INVALIDAS';
/**
 * 503 que SÍ envía cartera cuando no alcanza a Openpay (pago en línea). A diferencia de un 503 de proxy, no es un
 * problema de conexión del navegador: conserva su código y su mensaje, redactado para el cliente.
 */
export const CODIGO_PASARELA_NO_DISPONIBLE = 'PASARELA_NO_DISPONIBLE';

export const MENSAJE_SIN_CONEXION = 'No fue posible conectar con el servidor. Intente de nuevo.';
export const MENSAJE_ERROR_INESPERADO = 'Ocurrió un error inesperado. Intente de nuevo más tarde.';

/**
 * Error de la API ya traducido a un tipo propio.
 *
 * Los servicios responden siempre `{ codigo, mensaje, detalles }`; el interceptor de errores lo
 * convierte en esta clase para que los componentes no tengan que interpretar `HttpErrorResponse`.
 * Los componentes deciden qué hacer según `codigo` (p. ej. `CREDENCIALES_INVALIDAS`) y muestran `mensaje`,
 * que ya está redactado para el usuario.
 *
 * Equivalente en NestJS: una `HttpException` con cuerpo estándar, pero del lado del cliente.
 */
export class ApiError extends Error {
  constructor(
    /** Código HTTP; `0` cuando no hubo respuesta (red caída). */
    readonly status: number,
    /** Identificador estable en MAYÚSCULAS_CON_GUION_BAJO, p. ej. `LIMITE_EXCEDIDO`. */
    readonly codigo: string,
    /** Texto para mostrar al usuario. */
    readonly mensaje: string,
    /** Detalles por campo (validación), si el servicio los envía. */
    readonly detalles: readonly string[] = [],
    /** Segundos de espera indicados por la cabecera `Retry-After` (solo en 429). */
    readonly retryAfterSeconds: number | null = null,
  ) {
    super(mensaje);
    this.name = 'ApiError';
  }
}

/** Guarda de tipo para distinguir un `ApiError` de cualquier otro error en un `catch`/`error:`. */
export function esApiError(valor: unknown): valor is ApiError {
  return valor instanceof ApiError;
}

/**
 * Un error de conexión: no hubo respuesta (estado 0) o un proxy reportó el servicio caído (`SIN_CONEXION`).
 * Para una operación que cambia datos significa "no se sabe si llegó", y quien la reintenta debe poder
 * repetirla sin efectos dobles (llave de idempotencia) o recargar para comprobarlo.
 */
export function esErrorDeConexion(fallo: ApiError): boolean {
  return fallo.status === 0 || fallo.codigo === CODIGO_SIN_CONEXION;
}

/** Mensaje de respaldo cuando la respuesta no trae el cuerpo estándar (p. ej. una página HTML de error). */
function mensajePorEstado(status: number): string {
  switch (status) {
    case 400:
      return 'La solicitud no es válida. Revise los datos e intente de nuevo.';
    case 401:
      return 'Su sesión no es válida. Ingrese de nuevo.';
    case 403:
      return 'No tiene permiso para realizar esta operación.';
    case 404:
      return 'No se encontró el recurso solicitado.';
    default:
      return MENSAJE_ERROR_INESPERADO;
  }
}

/** Lee `Retry-After` en segundos (la API siempre lo envía como número entero). */
function leerRetryAfter(error: HttpErrorResponse): number | null {
  const valor = error.headers?.get('Retry-After');
  if (valor === null || valor === undefined) {
    return null;
  }
  const segundos = Number(valor);
  return Number.isFinite(segundos) && segundos >= 0 ? Math.ceil(segundos) : null;
}

/** `true` si el cuerpo tiene el formato estándar de error y el `codigo` indicado (con un `mensaje` de texto). */
function esCuerpoDeError(cuerpo: unknown, codigoEsperado: string): boolean {
  if (typeof cuerpo !== 'object' || cuerpo === null) {
    return false;
  }
  const { codigo, mensaje } = cuerpo as Record<string, unknown>;
  return codigo === codigoEsperado && typeof mensaje === 'string';
}

/** Estados con los que un proxy o balanceador avisa que no alcanzó al servicio (siempre es un problema de conexión). */
const ESTADOS_DE_PUERTA_DE_ENLACE: readonly number[] = [502, 503, 504];

/**
 * Traduce un `HttpErrorResponse` a `ApiError`:
 *  - 503 `PASARELA_NO_DISPONIBLE` con cuerpo estándar → se conserva (Openpay no respondió; el mensaje es del backend);
 *  - estado 0, 502, 503 o 504 → servidor inalcanzable: con el servicio caído, el proxy de desarrollo
 *    (o nginx) responde 5xx sin el cuerpo estándar, y para el usuario es lo mismo que no tener red;
 *  - cualquier otro 5xx sin cuerpo `{ codigo, mensaje }` → también `SIN_CONEXION`, por la misma razón;
 *  - cuerpo `{ codigo, mensaje, detalles }` → se usa tal cual (un 500 real del servicio conserva su
 *    `ERROR_INTERNO`);
 *  - cualquier otra cosa → mensaje genérico según el estado.
 */
export function aApiError(error: HttpErrorResponse): ApiError {
  // Excepción a la regla de los 5xx: el 503 de la pasarela trae un mensaje propio que el cliente debe leer.
  if (error.status === 503 && esCuerpoDeError(error.error, CODIGO_PASARELA_NO_DISPONIBLE)) {
    const { codigo, mensaje } = error.error as { codigo: string; mensaje: string };
    return new ApiError(error.status, codigo, mensaje);
  }
  if (error.status === 0 || ESTADOS_DE_PUERTA_DE_ENLACE.includes(error.status)) {
    return new ApiError(error.status, CODIGO_SIN_CONEXION, MENSAJE_SIN_CONEXION);
  }
  const cuerpo: unknown = error.error;
  const retryAfter = leerRetryAfter(error);
  if (typeof cuerpo === 'object' && cuerpo !== null) {
    const { codigo, mensaje, detalles } = cuerpo as Record<string, unknown>;
    if (typeof codigo === 'string' && typeof mensaje === 'string') {
      const lista = Array.isArray(detalles)
        ? detalles.filter((d): d is string => typeof d === 'string')
        : [];
      return new ApiError(error.status, codigo, mensaje, lista, retryAfter);
    }
  }
  if (error.status >= 500) {
    return new ApiError(error.status, CODIGO_SIN_CONEXION, MENSAJE_SIN_CONEXION);
  }
  const codigoGenerico = 'ERROR_DESCONOCIDO';
  return new ApiError(error.status, codigoGenerico, mensajePorEstado(error.status), [], retryAfter);
}
