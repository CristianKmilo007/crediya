import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import {
  CreditoDetalle,
  CreditoResumen,
  LIMITE_MOVIMIENTOS,
  PagoRealizado,
  PaginaMovimientos,
} from '../models/credito.model';

/** Ruta del servicio cartera (requiere sesión de CLIENTE). */
export const URL_CREDITOS = '/api/creditos';

/** Nombre de la cabecera que identifica un intento de pago (la define el backend). */
export const CABECERA_LLAVE_IDEMPOTENCIA = 'Idempotency-Key';

/**
 * Acceso a datos de los créditos del cliente (servicio cartera):
 *
 *  - `GET /api/creditos` → los créditos del cliente, el más reciente primero.
 *  - `GET /api/creditos/{id}` → un crédito con su calendario. 404 `CREDITO_NO_ENCONTRADO` si no existe o es de otro cliente.
 *  - `GET /api/creditos/{id}/movimientos?antesDe=&limite=` → una página del historial (paginación por cursor).
 *  - `POST /api/creditos/{id}/cuotas/{numero}/pago` con la cabecera `Idempotency-Key` → paga la cuota.
 *    409 `PAGO_DUPLICADO` si la llave ya se usó; 422 `CUOTA_FUERA_DE_ORDEN` si hay una cuota anterior pendiente.
 *
 * El token lo agrega el interceptor de autenticación y los errores llegan ya como `ApiError`.
 * Equivalente en React: las funciones `fetchCreditos`, `fetchCredito`, `fetchMovimientos` y `pagarCuota` de un
 * `useQuery`/`useMutation`; en NestJS, un repositorio HTTP.
 */
@Injectable({ providedIn: 'root' })
export class CreditosApi {
  private readonly http = inject(HttpClient);

  listar(): Observable<CreditoResumen[]> {
    return this.http.get<CreditoResumen[]>(URL_CREDITOS);
  }

  obtener(id: string): Observable<CreditoDetalle> {
    return this.http.get<CreditoDetalle>(`${URL_CREDITOS}/${encodeURIComponent(id)}`);
  }

  /**
   * Una página de movimientos, del más reciente al más antiguo.
   *
   * @param antesDe el `siguienteCursor` de la página anterior; sin él se pide la primera página
   * @param limite cuántos movimientos pedir (el backend acepta de 1 a 100)
   */
  movimientos(
    id: string,
    antesDe: string | null = null,
    limite: number = LIMITE_MOVIMIENTOS,
  ): Observable<PaginaMovimientos> {
    let params = new HttpParams().set('limite', limite);
    if (antesDe !== null) {
      params = params.set('antesDe', antesDe);
    }
    return this.http.get<PaginaMovimientos>(
      `${URL_CREDITOS}/${encodeURIComponent(id)}/movimientos`,
      {
        params,
      },
    );
  }

  /**
   * Paga la cuota `numero`. `llave` identifica el intento: reenviarla repite el MISMO intento (la usa un
   * reintento tras un error de red) y el backend responde 409 si ese intento ya se había aplicado.
   */
  pagar(id: string, numero: number, llave: string): Observable<PagoRealizado> {
    return this.http.post<PagoRealizado>(
      `${URL_CREDITOS}/${encodeURIComponent(id)}/cuotas/${numero}/pago`,
      null,
      { headers: { [CABECERA_LLAVE_IDEMPOTENCIA]: llave } },
    );
  }
}
