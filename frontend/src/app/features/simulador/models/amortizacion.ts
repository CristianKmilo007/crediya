import { Simulacion } from './simulacion.model';

/** Una fila de la tabla de amortización: lo que ocurre al pagar la cuota `numero`. */
export interface FilaAmortizacion {
  numero: number;
  /** Valor pagado en el mes (capital + interés). */
  cuota: number;
  /** Parte de la cuota que abona al capital. */
  capital: number;
  /** Parte de la cuota que se va en intereses. */
  interes: number;
  /** Saldo pendiente después de pagar esta cuota. */
  saldo: number;
}

/** Tasa mensual como fracción (0,0184…) a partir de la efectiva anual en porcentaje (24,5 → 1,245^(1/12) − 1). */
export function tasaMensualDesdeEfectivaAnual(efectivaAnualPorcentaje: number): number {
  return Math.pow(1 + efectivaAnualPorcentaje / 100, 1 / 12) - 1;
}

/** Redondea a centavos. Todos los cálculos de la proyección se hacen en pesos con 2 decimales. */
function aCentavos(valor: number): number {
  return Math.round(valor * 100) / 100;
}

/**
 * Proyección INDICATIVA de la amortización francesa a partir del resultado de la simulación.
 *
 * Por qué se calcula en el navegador: la API de simulación devuelve la cuota, no el calendario. Con
 * `monto`, `tasaEfectivaAnual` y `cuotaMensual` se puede reconstruir mes a mes:
 *   interés = saldo × tasa mensual;  capital = cuota − interés;  saldo nuevo = saldo − capital.
 * Los centavos pueden diferir de los de cartera, que calcula las cuotas definitivas al desembolsar el
 * crédito; por eso la interfaz lo rotula como estimación.
 *
 * La tasa mensual se deriva de la efectiva anual con toda la precisión, como hace el backend:
 * (1 + EA/100)^(1/12) − 1. No se usa el campo `tasaMensual` de la API porque viene redondeado a 4
 * decimales (1,8429 %) y ese redondeo, repetido 60 veces, desvía la proyección varios pesos.
 *
 * La última cuota se ajusta para dejar el saldo exactamente en cero (absorbe el redondeo acumulado).
 *
 * Es una función pura (sin Angular, sin estado): mismos datos, mismo resultado; por eso se prueba sin
 * TestBed. Equivalente en React: una función utilitaria que luego se envuelve con `useMemo`.
 */
export function proyectarAmortizacion(
  simulacion: Pick<Simulacion, 'monto' | 'tasaEfectivaAnual' | 'cuotaMensual' | 'plazoMeses'>,
): FilaAmortizacion[] {
  const tasa = tasaMensualDesdeEfectivaAnual(simulacion.tasaEfectivaAnual);
  const filas: FilaAmortizacion[] = [];
  let saldo = aCentavos(simulacion.monto);

  for (let numero = 1; numero <= simulacion.plazoMeses; numero++) {
    const interes = aCentavos(saldo * tasa);
    const esUltima = numero === simulacion.plazoMeses;
    const capital = esUltima ? saldo : aCentavos(simulacion.cuotaMensual - interes);
    const cuota = esUltima ? aCentavos(capital + interes) : simulacion.cuotaMensual;
    saldo = aCentavos(saldo - capital);
    filas.push({ numero, cuota, capital, interes, saldo });
  }
  return filas;
}
