import { InjectionToken } from '@angular/core';

/**
 * Reloj de la aplicación: una función que devuelve "ahora" en milisegundos desde 1970.
 *
 * Por qué un token y no `Date.now()` directo: lo que depende de "hoy" (por ejemplo marcar una cuota como
 * vencida) se vuelve imposible de probar si lee el reloj real. Con un token, la aplicación usa el reloj del
 * sistema y una prueba lo reemplaza por un valor fijo (`{ provide: RELOJ, useValue: () => fecha }`).
 *
 * Equivalente en NestJS: inyectar un `ClockService` en lugar de llamar a `new Date()`; en React, pasar la
 * fecha como prop o falsear los temporizadores. Solo se inyecta donde el "hoy" cambia el resultado.
 */
export const RELOJ = new InjectionToken<() => number>('RELOJ', {
  providedIn: 'root',
  factory: () => () => Date.now(),
});
