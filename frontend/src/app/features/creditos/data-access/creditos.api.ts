import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, shareReplay } from 'rxjs';

import {
  CreditoDetalle,
  CreditoResumen,
  LIMITE_MOVIMIENTOS,
  PagoConTarjetaSolicitud,
  PagoEnLinea,
  PagoRealizado,
  PaginaMovimientos,
  PasarelaActiva,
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
 *    409 `PAGO_SIMULADO_DESHABILITADO` si la pasarela activa es Openpay.
 *  - `GET /api/creditos/pagos/pasarela` → la pasarela activa (`simulada` u `openpay`).
 *  - `POST /api/creditos/{id}/cuotas/{numero}/pago-en-linea` → inicia un pago con Openpay (sin cuerpo).
 *    409 `PAGO_EN_LINEA_DESHABILITADO` (pasarela simulada), 409 `PAGO_EN_CURSO`, 503 `PASARELA_NO_DISPONIBLE`.
 *  - `POST /api/creditos/{id}/cuotas/{numero}/pago-con-tarjeta` con `{ tarjetaId, deviceSessionId }` → cobra la cuota
 *    con una tarjeta guardada. Responde un intento (`APROBADO`, `PENDIENTE` con `urlPago` si el banco pide 3D
 *    Secure, `PENDIENTE` sin `urlPago` si Openpay aún confirma, o `RECHAZADO`). 404 `CREDITO_NO_ENCONTRADO` o
 *    `TARJETA_NO_ENCONTRADA`; 409 `TARJETAS_NO_DISPONIBLES`, `PAGO_EN_CURSO` o `PAGINA_DE_PAGO_ABIERTA` (Openpay
 *    no permitió cerrar la página de pago que la cuota tenía abierta); 422 `CUOTA_FUERA_DE_ORDEN`; 400
 *    `DATOS_INVALIDOS`; 503 `PASARELA_NO_DISPONIBLE`.
 *  - `POST /api/creditos/pagos/intentos/{intentoId}/confirmacion` → confirma un intento con Openpay (sin cuerpo).
 *    Es idempotente: repetirla es seguro y nunca crea un intento nuevo.
 *
 * El token lo agrega el interceptor de autenticación y los errores llegan ya como `ApiError`.
 * Equivalente en React: las funciones `fetchCreditos`, `fetchCredito`, `fetchMovimientos` y `pagarCuota` de un
 * `useQuery`/`useMutation`; en NestJS, un repositorio HTTP.
 */
@Injectable({ providedIn: 'root' })
export class CreditosApi {
  private readonly http = inject(HttpClient);

  /**
   * La pasarela activa, guardada durante toda la sesión de la aplicación: no cambia sin reiniciar cartera, así
   * que se pregunta una sola vez. `shareReplay` repite la respuesta a quien la pida después; si la petición
   * falla, el error NO se guarda (`resetOnError` es `true` por defecto) y la siguiente llamada vuelve a preguntar.
   */
  private readonly pasarelaActiva$ = this.http
    .get<PasarelaActiva>(`${URL_CREDITOS}/pagos/pasarela`)
    .pipe(shareReplay({ bufferSize: 1, refCount: false }));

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

  /** La pasarela de pago activa; se consulta una vez y se reutiliza. Un error se propaga sin elegir una por defecto. */
  pasarela(): Observable<PasarelaActiva> {
    return this.pasarelaActiva$;
  }

  /** Inicia el pago en línea de la cuota `numero`: devuelve el intento y, si está pendiente, la URL de Openpay. */
  iniciarPagoEnLinea(id: string, numero: number): Observable<PagoEnLinea> {
    return this.http.post<PagoEnLinea>(
      `${URL_CREDITOS}/${encodeURIComponent(id)}/cuotas/${numero}/pago-en-linea`,
      null,
    );
  }

  /** Cobra la cuota `numero` con una tarjeta guardada; solo viajan el id de la tarjeta y el del dispositivo. */
  pagarConTarjeta(
    id: string,
    numero: number,
    solicitud: PagoConTarjetaSolicitud,
  ): Observable<PagoEnLinea> {
    return this.http.post<PagoEnLinea>(
      `${URL_CREDITOS}/${encodeURIComponent(id)}/cuotas/${numero}/pago-con-tarjeta`,
      solicitud,
    );
  }

  /** Pide a cartera confirmar con Openpay el intento al que volvió el cliente. Repetirla es seguro. */
  confirmarPagoEnLinea(intentoId: string): Observable<PagoEnLinea> {
    return this.http.post<PagoEnLinea>(
      `${URL_CREDITOS}/pagos/intentos/${encodeURIComponent(intentoId)}/confirmacion`,
      null,
    );
  }
}
