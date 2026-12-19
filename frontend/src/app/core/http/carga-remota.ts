import { DestroyRef, inject, signal, Signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, defer, EMPTY, Observable, Subject, switchMap, tap } from 'rxjs';

import { ApiError, esApiError, MENSAJE_ERROR_INESPERADO } from './api-error';

/** Estado de una lectura remota (una lista que se carga al abrir la pantalla y se puede recargar). */
export interface CargaRemota<T> {
  /** Último resultado correcto; `null` hasta la primera respuesta. Se conserva si una recarga falla. */
  readonly datos: Signal<T | null>;
  /** `true` mientras hay una petición en curso (la primera carga o una recarga). */
  readonly cargando: Signal<boolean>;
  /** Error de la última petición; `null` si salió bien o aún no termina. */
  readonly error: Signal<ApiError | null>;
  /** Lanza la petición; si había otra en curso, la cancela (`switchMap`). Sirve para "Actualizar" y "Reintentar". */
  cargar(): void;
}

/**
 * Envuelve una lectura `GET` en señales que una pantalla puede pintar directamente: datos, cargando y error.
 * Se llama en el constructor del componente (usa el contexto de inyección) y se cancela sola al destruirlo.
 *
 * Equivalente en React: un `useQuery` mínimo de TanStack Query (`data`, `isFetching`, `error`, `refetch`),
 * sin caché compartida. Se escribió aparte de `rxResource` de Angular porque esa API aún es experimental.
 *
 * Lo usan las pantallas de solicitudes, notificaciones y las siguientes que solo leen una lista.
 *
 * @param fuente función que crea la petición cada vez que se carga (así cada recarga pide datos nuevos)
 */
export function crearCargaRemota<T>(fuente: () => Observable<T>): CargaRemota<T> {
  const datos = signal<T | null>(null);
  const cargando = signal(false);
  const error = signal<ApiError | null>(null);
  const peticion$ = new Subject<void>();

  peticion$
    .pipe(
      switchMap(() => {
        cargando.set(true);
        error.set(null);
        // `defer` difiere la llamada a `fuente()` hasta la suscripción: si lanza una excepción síncrona,
        // `catchError` la recibe como cualquier otro error y el flujo sigue vivo para el siguiente `cargar()`.
        // Sin él, el `throw` mataría el `Subject` y las recargas posteriores no harían nada.
        return defer(fuente).pipe(
          tap((valor) => {
            datos.set(valor);
            cargando.set(false);
          }),
          catchError((fallo: unknown) => {
            error.set(
              esApiError(fallo)
                ? fallo
                : new ApiError(0, 'ERROR_DESCONOCIDO', MENSAJE_ERROR_INESPERADO),
            );
            cargando.set(false);
            return EMPTY;
          }),
        );
      }),
      takeUntilDestroyed(inject(DestroyRef)),
    )
    .subscribe();

  return {
    datos: datos.asReadonly(),
    cargando: cargando.asReadonly(),
    error: error.asReadonly(),
    cargar: () => peticion$.next(),
  };
}
