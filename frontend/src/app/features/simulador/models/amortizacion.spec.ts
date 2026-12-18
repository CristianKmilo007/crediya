import { proyectarAmortizacion } from './amortizacion';
import { montoValido, plazoValido, Simulacion, totalIntereses } from './simulacion.model';

/** Simulación real de la API: 10.000.000 a 24 meses, 24,50 % E.A. */
const SIMULACION: Simulacion = {
  monto: 10_000_000,
  plazoMeses: 24,
  tasaEfectivaAnual: 24.5,
  tasaMensual: 1.8429,
  cuotaMensual: 519_348.94,
  totalAPagar: 12_464_374.56,
};

describe('proyectarAmortizacion', () => {
  const filas = proyectarAmortizacion(SIMULACION);

  it('genera una fila por cuota', () => {
    expect(filas).toHaveLength(24);
    expect(filas.map((f) => f.numero)).toEqual(Array.from({ length: 24 }, (_, i) => i + 1));
  });

  it('el interés de la primera cuota es el monto por la tasa mensual', () => {
    expect(filas[0].interes).toBeCloseTo(184_290, 2);
    expect(filas[0].capital).toBeCloseTo(SIMULACION.cuotaMensual - 184_290, 2);
    expect(filas[0].saldo).toBeCloseTo(SIMULACION.monto - filas[0].capital, 2);
  });

  it('cada cuota es capital + interés y el saldo nunca sube', () => {
    for (const [i, fila] of filas.entries()) {
      expect(fila.cuota).toBeCloseTo(fila.capital + fila.interes, 2);
      if (i > 0) {
        expect(fila.saldo).toBeLessThan(filas[i - 1].saldo);
        expect(fila.interes).toBeLessThan(filas[i - 1].interes);
      }
    }
  });

  it('el capital abonado suma exactamente el monto y el saldo final es cero', () => {
    const capital = filas.reduce((suma, f) => suma + f.capital, 0);
    expect(capital).toBeCloseTo(SIMULACION.monto, 2);
    expect(filas.at(-1)?.saldo).toBe(0);
  });

  // La API entrega la tasa mensual con 4 decimales: ese redondeo hace que la proyección se desvíe unos pesos.
  it('la última cuota solo difiere de la cuota fija por el redondeo acumulado', () => {
    expect(Math.abs((filas.at(-1)?.cuota ?? 0) - SIMULACION.cuotaMensual)).toBeLessThan(15);
  });

  it('el total pagado queda cerca del total de la API (es una estimación)', () => {
    const total = filas.reduce((suma, f) => suma + f.cuota, 0);
    expect(Math.abs(total - SIMULACION.totalAPagar)).toBeLessThan(15);
  });

  it('funciona con el plazo mínimo y el máximo', () => {
    const corto = proyectarAmortizacion({
      monto: 1_000_000,
      plazoMeses: 6,
      tasaMensual: 1.8429,
      cuotaMensual: 175_000,
    });
    const largo = proyectarAmortizacion({
      monto: 50_000_000,
      plazoMeses: 60,
      tasaMensual: 1.8429,
      cuotaMensual: 1_480_000,
    });
    expect(corto).toHaveLength(6);
    expect(corto.at(-1)?.saldo).toBe(0);
    expect(largo).toHaveLength(60);
    expect(largo.at(-1)?.saldo).toBe(0);
  });
});

describe('modelo de simulación', () => {
  it('el total de intereses es total a pagar menos monto', () => {
    expect(totalIntereses(SIMULACION)).toBe(2_464_374.56);
  });

  it('valida los rangos de negocio', () => {
    expect(montoValido(1_000_000)).toBe(true);
    expect(montoValido(50_000_000)).toBe(true);
    expect(montoValido(999_999)).toBe(false);
    expect(montoValido(50_000_001)).toBe(false);
    expect(montoValido(1_500_000.5)).toBe(false);
    expect(montoValido(Number.NaN)).toBe(false);
    expect(plazoValido(6)).toBe(true);
    expect(plazoValido(60)).toBe(true);
    expect(plazoValido(5)).toBe(false);
    expect(plazoValido(61)).toBe(false);
  });
});
