import { Pipe, PipeTransform } from '@angular/core';

/** Pone el punto de miles a un número escrito solo con dígitos: `12500000` → `12.500.000`. */
export function separarMiles(digitos: string): string {
  return digitos.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
}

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
  // Se redondea a centavos con `Math.round` sobre el valor por 100, no con `toFixed`. Es una aproximación:
  // un valor cuyo doble queda apenas por debajo de la mitad (1.005 se guarda como 1.00499999…) baja a 1,00.
  // Los montos de la API ya traen dos decimales, así que en la práctica no hay medios centavos.
  const centavos = Math.round(Math.abs(valor) * 100);
  const enteros = Math.floor(centavos / 100);
  const decimales = String(centavos % 100).padStart(2, '0');
  const conMiles = separarMiles(String(enteros));
  const signo = valor < 0 && centavos > 0 ? '-' : '';
  return `${signo}$${conMiles},${decimales}`;
}

/**
 * Versión corta para ejes de gráficos: `12500000` → `$12,5 M`, `250000` → `$250 mil`, `0` → `$0`.
 * Por debajo del millón se muestran miles: redondear a una cifra decimal de millón daría `$0,3 M` para
 * 250.000, y un eje con 750.000, 500.000 y 250.000 se leería como $0,8 M, $0,5 M y $0,3 M.
 */
export function formatearMillones(valor: number): string {
  // Menos de mil pesos se muestran enteros: `Math.round(500 / 1000)` daría 1 y "$1 mil" para 500 pesos.
  const pesos = Math.round(valor);
  if (Math.abs(pesos) < 1_000) {
    return `$${pesos}`;
  }
  const miles = Math.round(valor / 1_000);
  if (Math.abs(miles) < 1_000) {
    return `$${miles} mil`;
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
