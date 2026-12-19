import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Notificacion } from '../models/notificacion.model';

/** Ruta del servicio notificaciones (requiere sesión de CLIENTE). */
export const URL_NOTIFICACIONES = '/api/notificaciones';

/**
 * Acceso a datos de las notificaciones: `GET /api/notificaciones` devuelve las 100 más recientes del
 * cliente autenticado, la más nueva primero. No hay paginación ni filtros.
 *
 * Equivalente en React: la función `fetchNotificaciones` de un `useQuery`; en NestJS, un repositorio HTTP.
 */
@Injectable({ providedIn: 'root' })
export class NotificacionesApi {
  private readonly http = inject(HttpClient);

  listar(): Observable<Notificacion[]> {
    return this.http.get<Notificacion[]>(URL_NOTIFICACIONES);
  }
}
