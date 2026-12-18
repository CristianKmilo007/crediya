import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { NuevaSolicitud, Solicitud } from '../models/solicitud.model';

/** Ruta del servicio solicitudes (requiere sesión de CLIENTE). */
export const URL_SOLICITUDES = '/api/solicitudes';

/**
 * Acceso a datos de las solicitudes del cliente: crear una y listar las propias.
 *
 *  - `POST /api/solicitudes` → 201 con la solicitud creada (estado `PENDIENTE`). Errores: 400
 *    `DATOS_INVALIDOS` con `detalles` por campo y 422 `MONTO_FUERA_DE_RANGO` / `PLAZO_FUERA_DE_RANGO`.
 *  - `GET /api/solicitudes/mias` → las solicitudes del cliente autenticado, la más reciente primero.
 *
 * El token lo agrega el interceptor de autenticación y los errores llegan ya como `ApiError`.
 * Equivalente en React: las funciones `crearSolicitud` y `fetchMisSolicitudes` que usarían un `useMutation`
 * y un `useQuery`; en NestJS, un repositorio HTTP.
 */
@Injectable({ providedIn: 'root' })
export class SolicitudesApi {
  private readonly http = inject(HttpClient);

  crear(solicitud: NuevaSolicitud): Observable<Solicitud> {
    return this.http.post<Solicitud>(URL_SOLICITUDES, solicitud);
  }

  listarMias(): Observable<Solicitud[]> {
    return this.http.get<Solicitud[]>(`${URL_SOLICITUDES}/mias`);
  }
}
