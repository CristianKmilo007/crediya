import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import {
  catchError,
  EMPTY,
  interval,
  map,
  merge,
  of,
  Subject,
  Subscription,
  switchMap,
  tap,
  timer,
} from 'rxjs';

import { RUTA_LOGIN } from '@/core/auth/rutas-inicio';
import { ROL } from '@/core/auth/sesion.model';
import { SessionStore } from '@/core/auth/session.store';
import {
  ApiError,
  CODIGO_LIMITE_EXCEDIDO,
  esApiError,
  MENSAJE_ERROR_INESPERADO,
} from '@/core/http/api-error';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardCardImports } from '@/shared/components/card';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';
import { formatearDinero } from '@/shared/ui/dinero.pipe';

import { ProyeccionAmortizacionComponent } from '../components/proyeccion-amortizacion';
import { AccionSolicitud, ResultadoCuponComponent } from '../components/resultado-cupon';
import { SimuladorControlesComponent } from '../components/simulador-controles';
import { SimulacionApi } from '../data-access/simulacion.api';
import { PARAMETROS_INICIALES, ParametrosSimulacion, Simulacion } from '../models/simulacion.model';

/** Tiempo que se espera después del último movimiento de los controles antes de consultar la API. */
export const ESPERA_ENTRE_CONSULTAS_MS = 500;
/** Espera por defecto si un 429 llega sin `Retry-After` (la ventana del límite es de un minuto). */
const ESPERA_POR_DEFECTO_S = 60;

/** Resultado de una consulta: o la simulación, o el error ya tipado. */
type Respuesta = { simulacion: Simulacion } | { error: ApiError };

/**
 * Página del simulador (`/`, pública) — contenedor: posee el estado y habla con la API.
 *
 * Flujo (equivalente a un `useEffect` con debounce y cancelación, o a un `useQuery` con `keepPreviousData`):
 *  1. `monto` y `plazo` son signals; los controles los modifican.
 *  2. Un pipeline de RxJS observa los cambios, espera 500 ms de calma (`timer`) y consulta la API.
 *     `switchMap` cancela la espera y la petición anteriores si llega un cambio nuevo.
 *  3. Si la API responde 429 `LIMITE_EXCEDIDO`, se muestra la espera indicada por `Retry-After`, se
 *     cuentan los segundos y se pausan las consultas; al terminar la cuenta se consulta de nuevo con los
 *     valores vigentes.
 *
 * Funciona igual con y sin sesión; solo cambia el destino del botón "Solicitar este crédito".
 */
@Component({
  selector: 'app-simulador-page',
  imports: [
    ZardAlertComponent,
    ZardButtonComponent,
    EncabezadoPaginaComponent,
    SimuladorControlesComponent,
    ResultadoCuponComponent,
    ProyeccionAmortizacionComponent,
    ...ZardCardImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Simule su crédito"
      descripcion="Elija el monto y el plazo y vea su cuota al instante. No necesita ingresar."
    />

    <div class="grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] lg:items-start">
      <z-card>
        <z-card-header>
          <z-card-title class="font-display text-lg" zTitle="Su crédito" />
          <z-card-description zDescription="Mueva los controles: el resultado se actualiza solo." />
        </z-card-header>
        <z-card-content>
          <app-simulador-controles
            [monto]="monto()"
            [plazo]="plazo()"
            (montoCambia)="monto.set($event)"
            (plazoCambia)="plazo.set($event)"
          />
        </z-card-content>
      </z-card>

      <div>
        @if (error(); as fallo) {
          @if (enEspera()) {
            <z-alert
              zRole="status"
              zTitle="Alcanzó el límite de simulaciones"
              [zDescription]="mensajeEspera()"
            />
          } @else {
            <z-alert
              zType="destructive"
              zRole="alert"
              zTitle="No fue posible simular"
              [zDescription]="fallo.mensaje"
            />
            <button z-button zType="outline" class="mt-3 h-10" type="button" (click)="reintentar()">
              Intentar de nuevo
            </button>
          }
        } @else {
          <app-resultado-cupon
            [simulacion]="simulacion()"
            [cargando]="cargando()"
            [solicitud]="solicitud()"
          />
        }
        <!-- Región "polite": un lector de pantalla anuncia el resultado cuando cambia, sin interrumpir. -->
        <p class="sr-only" aria-live="polite" aria-atomic="true">{{ anuncio() }}</p>
      </div>
    </div>

    @if (simulacion(); as s) {
      <div class="mt-8">
        <app-proyeccion-amortizacion [simulacion]="s" />
      </div>
    }
  `,
})
export class SimuladorPage {
  private readonly api = inject(SimulacionApi);
  private readonly sesion = inject(SessionStore);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly monto = signal(PARAMETROS_INICIALES.monto);
  protected readonly plazo = signal(PARAMETROS_INICIALES.plazo);

  protected readonly simulacion = signal<Simulacion | null>(null);
  protected readonly cargando = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  /** Segundos que faltan para poder simular de nuevo después de un 429; `0` si no hay espera. */
  protected readonly esperaRestante = signal(0);
  protected readonly enEspera = computed(() => this.esperaRestante() > 0);

  protected readonly mensajeEspera = computed(
    () =>
      `Podrá simular de nuevo en ${this.esperaRestante()} ${this.esperaRestante() === 1 ? 'segundo' : 'segundos'}. ` +
      'Puede seguir ajustando el monto y el plazo: el cálculo se actualizará al terminar la espera.',
  );

  protected readonly anuncio = computed(() => {
    const s = this.simulacion();
    return s
      ? `Cuota mensual de ${formatearDinero(s.cuotaMensual)} durante ${s.plazoMeses} meses. ` +
          `Total a pagar ${formatearDinero(s.totalAPagar)}.`
      : '';
  });

  /**
   * Destino del botón "Solicitar este crédito":
   *  - sin sesión → ingreso, con `returnUrl` apuntando a `/solicitudes?monto=..&plazo=..`;
   *  - cliente → `/solicitudes?monto=..&plazo=..` (el formulario de solicitud se prellena con esos valores);
   *  - analista → ninguno (los analistas no solicitan créditos).
   */
  protected readonly solicitud = computed<AccionSolicitud | null>(() => {
    const rol = this.sesion.rol();
    if (rol === ROL.ANALISTA) {
      return null;
    }
    const base = this.simulacion();
    const queryParams = {
      monto: base?.monto ?? this.monto(),
      plazo: base?.plazoMeses ?? this.plazo(),
    };
    if (rol === ROL.CLIENTE) {
      return { ruta: '/solicitudes', queryParams };
    }
    const destino = this.router.serializeUrl(
      this.router.createUrlTree(['/solicitudes'], { queryParams }),
    );
    return { ruta: RUTA_LOGIN, queryParams: { returnUrl: destino } };
  });

  private readonly reintento$ = new Subject<void>();
  private cuentaAtras?: Subscription;

  constructor() {
    const cambios$ = toObservable(
      computed<ParametrosSimulacion>(() => ({ monto: this.monto(), plazo: this.plazo() })),
    ).pipe(map((parametros) => ({ parametros, demoraMs: ESPERA_ENTRE_CONSULTAS_MS })));
    const reintentos$ = this.reintento$.pipe(
      map(() => ({ parametros: { monto: this.monto(), plazo: this.plazo() }, demoraMs: 0 })),
    );

    merge(cambios$, reintentos$)
      .pipe(
        // Un único switchMap cancela, ante un cambio nuevo, tanto la espera como la petición en vuelo.
        switchMap(({ parametros, demoraMs }, indice) =>
          timer(indice === 0 ? 0 : demoraMs).pipe(
            switchMap(() => {
              if (this.enEspera()) {
                return EMPTY; // En pausa por 429: se consultará al terminar la cuenta atrás.
              }
              this.cargando.set(true);
              this.error.set(null);
              return this.api.simular(parametros.monto, parametros.plazo).pipe(
                map((simulacion): Respuesta => ({ simulacion })),
                catchError((fallo: unknown) => of<Respuesta>({ error: this.comoApiError(fallo) })),
              );
            }),
          ),
        ),
        tap((respuesta) => this.aplicar(respuesta)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  protected reintentar(): void {
    this.reintento$.next();
  }

  private aplicar(respuesta: Respuesta): void {
    this.cargando.set(false);
    if ('simulacion' in respuesta) {
      this.simulacion.set(respuesta.simulacion);
      return;
    }
    this.simulacion.set(null);
    this.error.set(respuesta.error);
    if (respuesta.error.codigo === CODIGO_LIMITE_EXCEDIDO) {
      this.iniciarEspera(respuesta.error.retryAfterSeconds ?? ESPERA_POR_DEFECTO_S);
    }
  }

  /** Cuenta los segundos de la espera y, al llegar a cero, vuelve a consultar con los valores vigentes. */
  private iniciarEspera(segundos: number): void {
    this.cuentaAtras?.unsubscribe();
    this.esperaRestante.set(Math.max(segundos, 1));
    this.cuentaAtras = interval(1000)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.esperaRestante.update((s) => Math.max(s - 1, 0));
        if (this.esperaRestante() === 0) {
          this.cuentaAtras?.unsubscribe();
          this.reintento$.next();
        }
      });
  }

  private comoApiError(fallo: unknown): ApiError {
    return esApiError(fallo)
      ? fallo
      : new ApiError(0, 'ERROR_DESCONOCIDO', MENSAJE_ERROR_INESPERADO);
  }
}
