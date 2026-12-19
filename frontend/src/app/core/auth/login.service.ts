import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, tap } from 'rxjs';

import { CredencialesLogin, RespuestaLogin } from './sesion.model';
import { SessionStore } from './session.store';

/** Ruta del login. Los interceptors la usan para tratarla distinto (sin token, sin cierre de sesión por 401). */
export const URL_LOGIN = '/api/auth/login';

/**
 * Servicio de login: llama a `POST /api/auth/login` y, si responde bien, abre la sesión.
 *
 * Equivalente en React: la función `login()` de un `AuthProvider`, o un servicio `AuthService` en NestJS.
 * Un 401 `CREDENCIALES_INVALIDAS` llega como `ApiError` (lo traduce el interceptor de errores) y lo
 * muestra el formulario; este servicio no lo captura.
 */
@Injectable({ providedIn: 'root' })
export class LoginService {
  private readonly http = inject(HttpClient);
  private readonly sesion = inject(SessionStore);
  private readonly router = inject(Router);

  ingresar(credenciales: CredencialesLogin): Observable<RespuestaLogin> {
    return this.http
      .post<RespuestaLogin>(URL_LOGIN, credenciales)
      .pipe(tap((respuesta) => this.sesion.iniciar(respuesta)));
  }

  /** Cierra la sesión y deja la aplicación en la pantalla pública de inicio. */
  salir(): void {
    this.sesion.cerrar();
    void this.router.navigateByUrl('/');
  }
}
