import { DineroPipe, formatearDinero, formatearMillones } from './dinero.pipe';
import { formatearTasa, TasaPipe } from './tasa.pipe';

describe('formatearDinero', () => {
  it.each([
    [10_000_000, '$10.000.000,00'],
    [519348.94, '$519.348,94'],
    [0, '$0,00'],
    [999.5, '$999,50'],
    [1_234.005, '$1.234,01'],
    [50_000_000, '$50.000.000,00'],
  ])('%s → %s', (valor, esperado) => {
    expect(formatearDinero(valor)).toBe(esperado);
  });

  it('antepone el signo menos y no depende del idioma del navegador', () => {
    expect(formatearDinero(-1500.5)).toBe('-$1.500,50');
    expect(formatearDinero(Number.NaN)).toBe('');
  });

  it('el pipe devuelve texto vacío para null y undefined', () => {
    const pipe = new DineroPipe();
    expect(pipe.transform(2_500_000)).toBe('$2.500.000,00');
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
  });
});

describe('formatearMillones', () => {
  it('abrevia los ejes de los gráficos', () => {
    expect(formatearMillones(12_500_000)).toBe('$12,5 M');
    expect(formatearMillones(10_000_000)).toBe('$10 M');
    expect(formatearMillones(0)).toBe('$0');
  });

  it('por debajo del millón muestra miles en vez de redondear a $0,3 M', () => {
    expect(formatearMillones(250_000)).toBe('$250 mil');
    expect(formatearMillones(750_000)).toBe('$750 mil');
    expect(formatearMillones(1_500_000)).toBe('$1,5 M');
    expect(formatearMillones(999_600)).toBe('$1 M');
    expect(formatearMillones(400)).toBe('$400');
    // Menos de mil pesos son pesos enteros, no "$1 mil".
    expect(formatearMillones(500)).toBe('$500');
    expect(formatearMillones(999)).toBe('$999');
    expect(formatearMillones(1_000)).toBe('$1 mil');
    expect(formatearMillones(499.6)).toBe('$500');
  });
});

describe('formatearTasa', () => {
  it('usa coma decimal y el signo %', () => {
    expect(formatearTasa(24.5, 2)).toBe('24,50 %');
    expect(formatearTasa(1.8429, 4)).toBe('1,8429 %');
    expect(new TasaPipe().transform(null)).toBe('');
  });
});
