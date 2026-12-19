import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Simulacion } from '../models/simulacion.model';

/** Ruta del servicio de simulación (público, con límite de peticiones por IP). */
export const URL_SIMULACIONES = '/api/simulaciones';

/**
 * Acceso a datos del simulador: una sola operación, `GET /api/simulaciones?monto=&plazo=`.
 *
 * Los errores llegan ya como `ApiError` (los traduce el interceptor de errores): 400 `DATOS_INVALIDOS`,
 * 422 `MONTO_FUERA_DE_RANGO` / `PLAZO_FUERA_DE_RANGO` y 429 `LIMITE_EXCEDIDO` con `retryAfterSeconds`.
 *
 * Equivalente en React: la función `fetchSimulacion` que usaría un `useQuery` de TanStack Query;
 * en NestJS, un provider/servicio de repositorio. `HttpParams` arma y codifica la query string.
 */
@Injectable({ providedIn: 'root' })
export class SimulacionApi {
  private readonly http = inject(HttpClient);

  simular(monto: number, plazo: number): Observable<Simulacion> {
    const params = new HttpParams().set('monto', monto).set('plazo', plazo);
    return this.http.get<Simulacion>(URL_SIMULACIONES, { params });
  }
}
