import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';

import { URL_LOGIN } from '../auth/login.service';
import { SessionStore } from '../auth/session.store';
import { esLlamadaApi, rutaMismoOrigen } from './url-api';

/**
 * Interceptor de autenticación: agrega `Authorization: Bearer <token>` a las llamadas a la API.
 *
 * Reglas (por seguridad):
 *  - solo a rutas `/api/` del mismo origen: el token nunca viaja a un dominio de terceros;
 *  - nunca a la petición de login: todavía no hay token y no debe enviarse uno viejo.
 *
 * Equivalente en React: un `axios.interceptors.request.use(...)`; en NestJS sería un interceptor
 * del lado del cliente HTTP. Las peticiones son inmutables, por eso se clona.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const token = inject(SessionStore).token();
  if (!token || !esLlamadaApi(req.url) || rutaMismoOrigen(req.url) === URL_LOGIN) {
    return next(req);
  }
  return next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }));
};
