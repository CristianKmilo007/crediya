import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { URL_SOLICITUDES } from '@/features/solicitudes/data-access/solicitudes.api';
import { Solicitud } from '@/features/solicitudes/models/solicitud.model';

import { FiltroBandeja } from '../models/bandeja.model';

/**
 * Acceso a datos de la bandeja del analista (servicio solicitudes, rol ANALISTA):
 *
 *  - `GET /api/solicitudes?estado=PENDIENTE|APROBADA|RECHAZADA` → las solicitudes en ese estado.
 *  - `POST /api/solicitudes/{id}/aprobacion` (sin cuerpo) → aprueba una pendiente y devuelve la solicitud
 *    resuelta. 422 `CAPACIDAD_DE_PAGO_INSUFICIENTE` si la cuota supera el 30 % de los ingresos; 409
 *    `ESTADO_INVALIDO` si ya estaba resuelta; 409 `CONFLICTO_CONCURRENCIA` si cambió mientras se revisaba.
 *  - `POST /api/solicitudes/{id}/rechazo` con `{ motivo }` → rechaza una pendiente. 400 `DATOS_INVALIDOS` si el
 *    motivo está en blanco o pasa de 500 caracteres; los mismos 409.
 *
 * El token lo agrega el interceptor de autenticación y los errores llegan ya como `ApiError`.
 * Equivalente en React: las funciones `fetchSolicitudes`, `aprobar` y `rechazar` de un `useQuery`/`useMutation`.
 */
@Injectable({ providedIn: 'root' })
export class BandejaApi {
  private readonly http = inject(HttpClient);

  listar(estado: FiltroBandeja): Observable<Solicitud[]> {
    return this.http.get<Solicitud[]>(URL_SOLICITUDES, { params: new HttpParams().set('estado', estado) });
  }

  aprobar(id: string): Observable<Solicitud> {
    return this.http.post<Solicitud>(`${URL_SOLICITUDES}/${encodeURIComponent(id)}/aprobacion`, null);
  }

  rechazar(id: string, motivo: string): Observable<Solicitud> {
    return this.http.post<Solicitud>(`${URL_SOLICITUDES}/${encodeURIComponent(id)}/rechazo`, { motivo });
  }
}
