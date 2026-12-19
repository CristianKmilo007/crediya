import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';

import { ZardSonnerService } from '@/shared/components/sonner';

import { URL_LOGIN } from '../auth/login.service';
import { SessionStore } from '../auth/session.store';
import { aApiError, CODIGO_ERROR_INTERNO, MENSAJE_ERROR_INESPERADO } from './api-error';
import { esLlamadaApi, rutaMismoOrigen } from './url-api';

/**
 * Interceptor de errores: convierte cualquier `HttpErrorResponse` en un `ApiError` tipado y aplica
 * las reglas transversales, para que cada pantalla solo se ocupe de su propio caso.
 *
 *  - 401 en una llamada a la API propia (`/api/` del mismo origen) menos el login → la sesión ya no vale: se
 *    cierra y se lleva al ingreso
 *    (`/ingresar?returnUrl=...`). El 401 `CREDENCIALES_INVALIDAS` del login NO cierra nada: el
 *    formulario lo muestra. Solo cierra si la petición salió con el token que sigue vigente: el 401
 *    tardío de una sesión anterior no cierra la nueva.
 *  - 500 `ERROR_INTERNO` → aviso (toast) genérico, porque ninguna pantalla puede resolverlo.
 *  - Sin conexión (estado 0, 502, 503, 504 o un 5xx sin el cuerpo estándar) → `ApiError` con el mensaje
 *    de red caída; la pantalla decide cómo mostrarlo.
 *
 * Equivalente en React: `axios.interceptors.response.use(ok, errorHandler)`; en NestJS, un
 * `ExceptionFilter` (pero aquí traduce errores recibidos en vez de emitirlos).
 */
export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const sesion = inject(SessionStore);
  const sonner = inject(ZardSonnerService);
  // El token que estaba vigente cuando salió la petición (el auth interceptor lee el mismo valor).
  const tokenAlEnviar = sesion.token();

  return next(req).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) {
        return throwError(() => error);
      }
      const apiError = aApiError(error);
      const esLogin = rutaMismoOrigen(req.url) === URL_LOGIN;

      // Solo un 401 de la API propia (mismo origen, ruta `/api/`) dice algo sobre la sesión: el 401 de un
      // tercero o de un recurso estático no debe cerrarla. Además, un 401 tardío de una petición enviada
      // con el token A no debe cerrar la sesión B si el usuario salió y volvió a entrar mientras tanto:
      // solo cuenta si la petición llevaba el token vigente.
      if (
        apiError.status === 401 &&
        esLlamadaApi(req.url) &&
        !esLogin &&
        sesion.token() === tokenAlEnviar
      ) {
        sesion.expirar();
      }
      if (apiError.status === 500 && apiError.codigo === CODIGO_ERROR_INTERNO) {
        sonner.error(MENSAJE_ERROR_INESPERADO);
      }
      return throwError(() => apiError);
    }),
  );
};
