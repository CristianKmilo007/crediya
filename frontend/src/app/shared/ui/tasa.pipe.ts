import { Pipe, PipeTransform } from '@angular/core';

/**
 * Formatea un porcentaje con coma decimal y el signo %: `24.5` con 2 decimales → `24,50 %`.
 * Mismo criterio que `formatearDinero`: no depende del idioma del navegador.
 */
export function formatearTasa(valor: number, decimales = 2): string {
  return Number.isFinite(valor) ? `${valor.toFixed(decimales).replace('.', ',')} %` : '';
}

/** Pipe de plantilla: `{{ simulacion.tasaMensual | tasa: 4 }}`. */
@Pipe({ name: 'tasa' })
export class TasaPipe implements PipeTransform {
  transform(valor: number | null | undefined, decimales = 2): string {
    return valor === null || valor === undefined ? '' : formatearTasa(valor, decimales);
  }
}
