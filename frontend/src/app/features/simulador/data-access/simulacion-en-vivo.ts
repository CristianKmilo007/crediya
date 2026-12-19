import { computed, DestroyRef, inject, signal, Signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import {
  catchError,
  EMPTY,
  interval,
  map,
  merge,
  Observable,
  of,
  Subject,
  Subscription,
  switchMap,
  timer,
} from 'rxjs';

import {
  ApiError,
  CODIGO_LIMITE_EXCEDIDO,
  esApiError,
  MENSAJE_ERROR_INESPERADO,
} from '@/core/http/api-error';

import { ParametrosSimulacion, Simulacion } from '../models/simulacion.model';
import { SimulacionApi } from './simulacion.api';

/** Tiempo que se espera después del último cambio de los parámetros antes de consultar la API. */
export const ESPERA_ENTRE_CONSULTAS_MS = 500;
/** Espera por defecto si un 429 llega sin `Retry-After` (la ventana del límite es de un minuto). */
const ESPERA_POR_DEFECTO_S = 60;

/** Estado y acciones de una simulación "en vivo" (la que se recalcula sola al cambiar los parámetros). */
export interface SimulacionEnVivo {
  /** Último resultado correcto; `null` si aún no hay, si hubo un error o si los parámetros no son válidos. */
  readonly simulacion: Signal<Simulacion | null>;
  /** `true` mientras hay una petición en curso. */
  readonly cargando: Signal<boolean>;
  readonly error: Signal<ApiError | null>;
  /** Segundos que faltan para poder simular de nuevo después de un 429; `0` si no hay espera. */
  readonly esperaRestante: Signal<number>;
  readonly enEspera: Signal<boolean>;
  /** Texto para el usuario durante la espera de un 429. */
  readonly mensajeEspera: Signal<string>;
  /** Vuelve a consultar de inmediato con los parámetros vigentes (botón "Intentar de nuevo"). */
  reintentar(): void;
}

/** Resultado de una consulta: la simulación, el error ya tipado, o "nada que consultar". */
type Respuesta = { simulacion: Simulacion } | { error: ApiError } | { vacia: true };

/**
 * Crea la simulación en vivo para los parámetros que entrega la signal `parametros`. Se llama en el
 * constructor de un componente (necesita el contexto de inyección): lo usan el simulador y el
 * formulario de solicitud, que muestran la misma cuota con la misma lógica.
 *
 * Flujo (equivalente a un `useEffect` con debounce y cancelación, o a un `useQuery` con `keepPreviousData`):
 *  1. Un pipeline de RxJS observa los cambios de `parametros`, espera 500 ms de calma (`timer`) y consulta
 *     la API. `switchMap` cancela la espera y la petición anteriores si llega un cambio nuevo; la primera
 *     consulta sale sin espera.
 *  2. Si `parametros` es `null` (el formulario aún no tiene valores válidos) no se consulta nada y se
 *     cancela lo que estuviera en curso.
 *  3. Si la API responde 429 `LIMITE_EXCEDIDO`, se muestra la espera indicada por `Retry-After`, se
 *     cuentan los segundos y se pausan las consultas; al terminar la cuenta se consulta de nuevo con los
 *     valores vigentes.
 *
 * Todo se cancela solo cuando se destruye el componente (`takeUntilDestroyed`).
 */
export function crearSimulacionEnVivo(
  parametros: Signal<ParametrosSimulacion | null>,
): SimulacionEnVivo {
  const api = inject(SimulacionApi);
  const destroyRef = inject(DestroyRef);

  const simulacion = signal<Simulacion | null>(null);
  const cargando = signal(false);
  const error = signal<ApiError | null>(null);
  const esperaRestante = signal(0);
  const enEspera = computed(() => esperaRestante() > 0);
  const mensajeEspera = computed(
    () =>
      `Podrá simular de nuevo en ${esperaRestante()} ${esperaRestante() === 1 ? 'segundo' : 'segundos'}. ` +
      'Puede seguir ajustando el monto y el plazo: el cálculo se actualizará al terminar la espera.',
  );

  const reintento$ = new Subject<void>();
  let cuentaAtras: Subscription | undefined;

  /** Cuenta los segundos de la espera y, al llegar a cero, vuelve a consultar con los valores vigentes. */
  const iniciarEspera = (segundos: number): void => {
    cuentaAtras?.unsubscribe();
    esperaRestante.set(Math.max(segundos, 1));
    cuentaAtras = interval(1000)
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe(() => {
        esperaRestante.update((s) => Math.max(s - 1, 0));
        if (esperaRestante() === 0) {
          cuentaAtras?.unsubscribe();
          reintento$.next();
        }
      });
  };

  const aplicar = (respuesta: Respuesta): void => {
    cargando.set(false);
    if ('simulacion' in respuesta) {
      simulacion.set(respuesta.simulacion);
      return;
    }
    simulacion.set(null);
    if ('vacia' in respuesta) {
      // Sin parámetros válidos no hay nada que mostrar; el aviso de un 429 sigue vigente hasta que termine.
      if (!enEspera()) {
        error.set(null);
      }
      return;
    }
    error.set(respuesta.error);
    if (respuesta.error.codigo === CODIGO_LIMITE_EXCEDIDO) {
      iniciarEspera(respuesta.error.retryAfterSeconds ?? ESPERA_POR_DEFECTO_S);
    }
  };

  const comoApiError = (fallo: unknown): ApiError =>
    esApiError(fallo) ? fallo : new ApiError(0, 'ERROR_DESCONOCIDO', MENSAJE_ERROR_INESPERADO);

  const consultar = (p: ParametrosSimulacion): Observable<Respuesta> => {
    if (enEspera()) {
      return EMPTY; // En pausa por 429: se consultará al terminar la cuenta atrás.
    }
    cargando.set(true);
    error.set(null);
    return api.simular(p.monto, p.plazo).pipe(
      map((resultado): Respuesta => ({ simulacion: resultado })),
      catchError((fallo: unknown) => of<Respuesta>({ error: comoApiError(fallo) })),
    );
  };

  const cambios$ = toObservable(parametros).pipe(
    map((p) => ({ parametros: p, demoraMs: ESPERA_ENTRE_CONSULTAS_MS })),
  );
  const reintentos$ = reintento$.pipe(map(() => ({ parametros: parametros(), demoraMs: 0 })));

  merge(cambios$, reintentos$)
    .pipe(
      // Un único switchMap cancela, ante un cambio nuevo, tanto la espera como la petición en vuelo.
      switchMap(({ parametros: p, demoraMs }, indice) => {
        if (p === null) {
          return of<Respuesta>({ vacia: true });
        }
        return timer(indice === 0 ? 0 : demoraMs).pipe(switchMap(() => consultar(p)));
      }),
      takeUntilDestroyed(destroyRef),
    )
    .subscribe(aplicar);

  return {
    simulacion: simulacion.asReadonly(),
    cargando: cargando.asReadonly(),
    error: error.asReadonly(),
    esperaRestante: esperaRestante.asReadonly(),
    enEspera,
    mensajeEspera,
    reintentar: () => reintento$.next(),
  };
}
