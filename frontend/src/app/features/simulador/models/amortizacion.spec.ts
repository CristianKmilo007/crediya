import { proyectarAmortizacion, tasaMensualDesdeEfectivaAnual } from './amortizacion';
import { montoValido, plazoValido, Simulacion, totalIntereses } from './simulacion.model';

/**
 * Simulación tal como la devolvería el backend: 50.000.000 a 60 meses al 24,50 % E.A. (la tasa sembrada).
 * La cuota sale de la fórmula del dominio (amortización francesa, tasa mensual con 12 decimales, redondeo
 * a centavos): 50.000.000 × i / (1 − (1 + i)^−60) = 1.384.212,91; el total es la cuota por 60.
 */
const SIMULACION: Simulacion = {
  monto: 50_000_000,
  plazoMeses: 60,
  tasaEfectivaAnual: 24.5,
  tasaMensual: 1.8429,
  cuotaMensual: 1_384_212.91,
  totalAPagar: 83_052_774.6,
};

/**
 * Diferencia máxima aceptada, en pesos, entre la proyección y las cifras de la API. La proyección parte de
 * la cuota ya redondeada a centavos, así que la última cuota (que absorbe el saldo restante) puede
 * diferir unos centavos de la cuota fija; un peso es holgado para 60 cuotas y detecta cualquier deriva real.
 */
const TOLERANCIA_PESOS = 1;

describe('tasaMensualDesdeEfectivaAnual', () => {
  it('capitalizada 12 veces devuelve la tasa efectiva anual', () => {
    const mensual = tasaMensualDesdeEfectivaAnual(24.5);
    expect(Math.pow(1 + mensual, 12) - 1).toBeCloseTo(0.245, 12);
    expect(mensual).toBeCloseTo(0.01842905119, 11);
  });
});

describe('proyectarAmortizacion', () => {
  const filas = proyectarAmortizacion(SIMULACION);

  it('genera una fila por cuota', () => {
    expect(filas).toHaveLength(60);
    expect(filas.map((f) => f.numero)).toEqual(Array.from({ length: 60 }, (_, i) => i + 1));
  });

  it('el interés de la primera cuota es el monto por la tasa mensual completa', () => {
    // 50.000.000 × 0,01842905119… = 921.452,56; con la tasa redondeada a 4 decimales saldría 921.450,00.
    expect(filas[0].interes).toBeCloseTo(921_452.56, 2);
    expect(filas[0].capital).toBeCloseTo(SIMULACION.cuotaMensual - filas[0].interes, 2);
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

  it('la última cuota difiere de la cuota fija menos de la tolerancia', () => {
    const diferencia = Math.abs((filas.at(-1)?.cuota ?? 0) - SIMULACION.cuotaMensual);
    expect(diferencia).toBeLessThan(TOLERANCIA_PESOS);
  });

  it('el total pagado queda dentro de la tolerancia respecto del total de la API', () => {
    const total = filas.reduce((suma, f) => suma + f.cuota, 0);
    expect(Math.abs(total - SIMULACION.totalAPagar)).toBeLessThan(TOLERANCIA_PESOS);
  });

  it('funciona con el plazo mínimo (1.000.000 a 6 meses, cuota 177.580,51)', () => {
    const corto = proyectarAmortizacion({
      monto: 1_000_000,
      plazoMeses: 6,
      tasaEfectivaAnual: 24.5,
      cuotaMensual: 177_580.51,
    });
    expect(corto).toHaveLength(6);
    expect(corto.at(-1)?.saldo).toBe(0);
    expect(Math.abs((corto.at(-1)?.cuota ?? 0) - 177_580.51)).toBeLessThan(TOLERANCIA_PESOS);
  });
});

describe('modelo de simulación', () => {
  it('el total de intereses es total a pagar menos monto', () => {
    expect(totalIntereses(SIMULACION)).toBe(33_052_774.6);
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
