/**
 * Modelos del simulador. Los nombres de campo coinciden con la respuesta de
 * `GET /api/simulaciones?monto=&plazo=` (servicio solicitudes).
 */

/**
 * Resultado de una simulación. Convenciones de la API:
 *  - los montos son números en pesos con 2 decimales;
 *  - las tasas son porcentajes: `tasaEfectivaAnual` 24.5 significa 24,50 % E.A.; `tasaMensual` trae 4 decimales.
 */
export interface Simulacion {
  monto: number;
  plazoMeses: number;
  tasaEfectivaAnual: number;
  tasaMensual: number;
  cuotaMensual: number;
  totalAPagar: number;
}

/** Parámetros de entrada del simulador. */
export interface ParametrosSimulacion {
  monto: number;
  plazo: number;
}

/**
 * Rangos de negocio que valida el dominio (responde 422 fuera de ellos). El frontend los usa para
 * limitar los controles y no enviar peticiones que ya se sabe que fallarían.
 */
export const RANGO_MONTO = { min: 1_000_000, max: 50_000_000, paso: 100_000 } as const;
export const RANGO_PLAZO = { min: 6, max: 60, paso: 1 } as const;

/** Valores con los que arranca el simulador. */
export const PARAMETROS_INICIALES: ParametrosSimulacion = { monto: 10_000_000, plazo: 24 };

/** Intereses totales del crédito: lo que se paga de más sobre el monto prestado. */
export function totalIntereses(simulacion: Simulacion): number {
  return Math.round((simulacion.totalAPagar - simulacion.monto) * 100) / 100;
}

/** `true` si el monto es un entero de pesos dentro del rango permitido. */
export function montoValido(monto: number): boolean {
  return Number.isInteger(monto) && monto >= RANGO_MONTO.min && monto <= RANGO_MONTO.max;
}

/** `true` si el plazo es un entero de meses dentro del rango permitido. */
export function plazoValido(plazo: number): boolean {
  return Number.isInteger(plazo) && plazo >= RANGO_PLAZO.min && plazo <= RANGO_PLAZO.max;
}
