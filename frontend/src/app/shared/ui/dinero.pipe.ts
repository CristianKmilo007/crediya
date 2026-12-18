import { Pipe, PipeTransform } from '@angular/core';

/**
 * Da formato de pesos colombianos a un número: `10000000` → `$10.000.000,00`.
 *
 * Por qué no se usa `CurrencyPipe` ni `Intl.NumberFormat`: dependen del idioma del navegador y de la
 * versión de los datos regionales (ICU), así que el mismo monto podría verse distinto en dos equipos.
 * Aquí el formato es fijo: punto para los miles, coma para los decimales y siempre dos decimales,
 * igual que los montos que entrega la API.
 *
 * Es una función pura sin dependencias, por eso es fácil de probar y se puede reutilizar fuera de plantillas.
 */
export function formatearDinero(valor: number): string {
  if (!Number.isFinite(valor)) {
    return '';
  }
  // Se redondea a centavos con enteros para evitar errores de coma flotante (1.005 → 1.01).
  const centavos = Math.round(Math.abs(valor) * 100);
  const enteros = Math.floor(centavos / 100);
  const decimales = String(centavos % 100).padStart(2, '0');
  const conMiles = String(enteros).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  const signo = valor < 0 && centavos > 0 ? '-' : '';
  return `${signo}$${conMiles},${decimales}`;
}

/** Versión corta para ejes de gráficos: `12500000` → `$12,5 M`, `800000` → `$0,8 M`, `0` → `$0`. */
export function formatearMillones(valor: number): string {
  if (valor === 0) {
    return '$0';
  }
  const millones = Math.round((valor / 1_000_000) * 10) / 10;
  return `$${String(millones).replace('.', ',')} M`;
}

/**
 * Pipe de plantilla: `{{ simulacion.cuotaMensual | dinero }}`.
 * Equivalente en React: llamar a una función `formatearDinero(valor)` dentro del JSX. Los pipes son
 * funciones puras que las plantillas de Angular pueden invocar con la sintaxis `valor | pipe`.
 */
@Pipe({ name: 'dinero' })
export class DineroPipe implements PipeTransform {
  transform(valor: number | null | undefined): string {
    return valor === null || valor === undefined ? '' : formatearDinero(valor);
  }
}
