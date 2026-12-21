import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  ApiError,
  CODIGO_ERROR_INTERNO,
  CODIGO_PASARELA_NO_DISPONIBLE,
  esApiError,
  esErrorDeConexion,
  MENSAJE_ERROR_INESPERADO,
} from '@/core/http/api-error';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { PagoResultadoComponent, VistaPago } from '../components/pago-resultado';
import { CreditosApi } from '../data-access/creditos.api';
import {
  CODIGO_CREDITO_NO_ENCONTRADO,
  CODIGO_PAGO_EN_LINEA_DESHABILITADO,
  ESTADO_PAGO_EN_LINEA,
  PagoEnLinea,
} from '../models/credito.model';

/** Cuántas veces se vuelve a consultar sola la pantalla mientras Openpay siga procesando el pago. */
export const REINTENTOS_AUTOMATICOS = 3;
/** Espera entre una consulta automática y la siguiente, en milisegundos. */
export const ESPERA_REINTENTO_MS = 3_000;

/**
 * Página de retorno de Openpay (`/creditos/pagos/:intentoId`, rol CLIENTE) — contenedor.
 *
 * Openpay devuelve al cliente a esta dirección con una carga completa de la página (no es una navegación de
 * Angular). Al abrirse:
 *  1. Pide a cartera confirmar el intento (`POST .../pagos/intentos/{intentoId}/confirmacion`). Los parámetros de
 *     consulta que Openpay agregue (como `?id=`) se IGNORAN a propósito: cartera consulta a Openpay con su propia
 *     llave y no confía en nada que llegue por la dirección.
 *  2. Dibuja el resultado con `app-pago-resultado`.
 *  3. Si el intento sigue PENDIENTE, vuelve a consultar sola hasta `REINTENTOS_AUTOMATICOS` veces, cada
 *     `ESPERA_REINTENTO_MS`; después ofrece "Verificar de nuevo", que reinicia ese conteo. La confirmación es
 *     idempotente, así que repetirla es seguro y nunca crea un intento nuevo.
 *
 * La sesión vive en `sessionStorage` y sobrevive al viaje a Openpay en la misma pestaña y el mismo origen. Si el
 * cliente llega sin sesión (otro origen, token vencido), el guard de la ruta lo lleva al ingreso con
 * `returnUrl` y, al ingresar, vuelve aquí.
 *
 * El temporizador se cancela al destruirse la página, y también si se pide una consulta manual.
 *
 * Equivalente en React: un componente de página con un `useQuery` que reintenta con `refetchInterval` limitado.
 */
@Component({
  selector: 'app-pago-retorno-page',
  imports: [EncabezadoPaginaComponent, PagoResultadoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Resultado de su pago"
      descripcion="Confirmamos con Openpay si su pago se completó."
    />
    <app-pago-resultado
      [vista]="vista()"
      [pago]="pago()"
      [mensaje]="mensaje()"
      [agotado]="agotado()"
      [consultando]="consultando()"
      (verificar)="verificar()"
    />
  `,
})
export class PagoRetornoPage {
  /** Identificador del intento (parámetro `:intentoId` de la ruta, entregado por `withComponentInputBinding`). */
  readonly intentoId = input.required<string>();

  private readonly api = inject(CreditosApi);
  private readonly destroyRef = inject(DestroyRef);

  /** El último intento devuelto por cartera; `null` hasta la primera respuesta o tras un error. */
  protected readonly pago = signal<PagoEnLinea | null>(null);
  /** El último error de la confirmación; `null` si la última consulta fue bien. */
  private readonly fallo = signal<ApiError | null>(null);
  protected readonly consultando = signal(true);
  /** `true` cuando se agotaron las consultas automáticas de un pago que sigue pendiente. */
  protected readonly agotado = signal(false);

  /** Consultas automáticas ya programadas desde la última consulta manual (o desde que se abrió la página). */
  private reintentosHechos = 0;
  private temporizador: ReturnType<typeof setTimeout> | undefined;

  protected readonly mensaje = computed(() => this.fallo()?.mensaje ?? null);

  /** Qué vista corresponde a la última respuesta de cartera. */
  protected readonly vista = computed<VistaPago>(() => {
    const fallo = this.fallo();
    if (fallo !== null) {
      if (fallo.status === 404 || fallo.codigo === CODIGO_CREDITO_NO_ENCONTRADO) {
        return 'no-encontrado';
      }
      // Solo el código `PASARELA_NO_DISPONIBLE` dice que el problema es Openpay; cualquier otro fallo de conexión
      // (sin red, `SIN_CONEXION`, 502, 503 o 504 de un proxy) es del servidor y se avisa con un texto genérico.
      if (fallo.codigo === CODIGO_PASARELA_NO_DISPONIBLE) {
        return 'sin-pasarela';
      }
      if (esErrorDeConexion(fallo) || [502, 503, 504].includes(fallo.status)) {
        return 'sin-conexion';
      }
      if (fallo.codigo === CODIGO_PAGO_EN_LINEA_DESHABILITADO) {
        return 'deshabilitado';
      }
      return 'error';
    }
    switch (this.pago()?.estado) {
      case undefined:
        return 'confirmando';
      case ESTADO_PAGO_EN_LINEA.APROBADO:
        return 'aprobado';
      case ESTADO_PAGO_EN_LINEA.PENDIENTE:
        return 'procesando';
      case ESTADO_PAGO_EN_LINEA.RECHAZADO:
        return 'rechazado';
      case ESTADO_PAGO_EN_LINEA.FALLIDO:
        return 'fallido';
      default:
        return 'error';
    }
  });

  constructor() {
    // Sin temporizadores colgados: al destruirse la página no queda ninguna consulta programada.
    this.destroyRef.onDestroy(() => this.cancelarTemporizador());

    // Confirma al abrir la página y, si el `intentoId` de la ruta cambia, empieza de cero.
    effect(() => {
      this.intentoId();
      untracked(() => {
        this.pago.set(null);
        this.fallo.set(null);
        this.agotado.set(false);
        this.reintentosHechos = 0;
        this.consultar();
      });
    });
  }

  /** El cliente pidió "Verificar de nuevo": se reinicia el conteo de consultas automáticas. */
  protected verificar(): void {
    if (this.consultando()) {
      return;
    }
    this.agotado.set(false);
    this.reintentosHechos = 0;
    this.consultar();
  }

  /** Pide a cartera confirmar el intento y decide si hay que volver a consultar. */
  private consultar(): void {
    this.cancelarTemporizador();
    this.consultando.set(true);
    this.api
      .confirmarPagoEnLinea(this.intentoId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pago) => {
          this.consultando.set(false);
          this.fallo.set(null);
          this.pago.set(pago);
          if (pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE) {
            this.programarReintento();
          }
        },
        error: (error: unknown) => {
          this.consultando.set(false);
          this.fallo.set(
            esApiError(error)
              ? error
              : new ApiError(0, CODIGO_ERROR_INTERNO, MENSAJE_ERROR_INESPERADO),
          );
        },
      });
  }

  /** Programa la siguiente consulta automática, o marca que se agotaron. */
  private programarReintento(): void {
    if (this.reintentosHechos >= REINTENTOS_AUTOMATICOS) {
      this.agotado.set(true);
      return;
    }
    this.reintentosHechos++;
    this.temporizador = setTimeout(() => this.consultar(), ESPERA_REINTENTO_MS);
  }

  private cancelarTemporizador(): void {
    clearTimeout(this.temporizador);
    this.temporizador = undefined;
  }
}
