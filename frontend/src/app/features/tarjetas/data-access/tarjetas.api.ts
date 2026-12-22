import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { URL_CREDITOS, CreditosApi } from '@/features/creditos/data-access/creditos.api';
import { ConfigTarjetas } from '@/features/creditos/models/credito.model';

import { NuevaTarjeta, Tarjeta } from '../models/tarjeta.model';

/**
 * Acceso a datos de las tarjetas guardadas del cliente (servicio cartera, rol CLIENTE):
 *
 *  - `GET /api/creditos/tarjetas` → hasta 10 tarjetas.
 *  - `POST /api/creditos/tarjetas` con `{ tokenId, deviceSessionId }` → guarda la tarjeta (201).
 *    409 `TARJETAS_NO_DISPONIBLES`, `TARJETA_YA_GUARDADA` o `TARJETAS_LIMITE`; 422 `TARJETA_NUMERO_INVALIDO`,
 *    `TARJETA_VENCIDA`, `TARJETA_CVV_INVALIDO`, `TARJETA_RECHAZADA` o `TARJETA_TOKEN_INVALIDO`; 400
 *    `DATOS_INVALIDOS`; 503 `PASARELA_NO_DISPONIBLE`.
 *  - `DELETE /api/creditos/tarjetas/{id}` → 204, o 404 `TARJETA_NO_ENCONTRADA`.
 *
 * Todos los errores llegan como `ApiError` con un mensaje en español listo para mostrar. Ninguna llamada envía
 * datos de la tarjeta: solo el token que Openpay.js creó.
 */
@Injectable({ providedIn: 'root' })
export class TarjetasApi {
  private readonly http = inject(HttpClient);
  private readonly creditos = inject(CreditosApi);

  /**
   * Los datos de Openpay para leer tarjetas, o `null` si guardar tarjetas no está disponible. Reutiliza la
   * respuesta guardada de `CreditosApi.pasarela()`: no hace una segunda consulta.
   */
  configuracion(): Observable<ConfigTarjetas | null> {
    return this.creditos.pasarela().pipe(map((activa) => activa.tarjetas ?? null));
  }

  listar(): Observable<Tarjeta[]> {
    return this.http.get<Tarjeta[]>(`${URL_CREDITOS}/tarjetas`);
  }

  /** Guarda la tarjeta a la que corresponde el token; responde con la tarjeta ya guardada. */
  guardar(nueva: NuevaTarjeta): Observable<Tarjeta> {
    return this.http.post<Tarjeta>(`${URL_CREDITOS}/tarjetas`, nueva);
  }

  borrar(id: string): Observable<void> {
    return this.http.delete<void>(`${URL_CREDITOS}/tarjetas/${encodeURIComponent(id)}`);
  }
}
