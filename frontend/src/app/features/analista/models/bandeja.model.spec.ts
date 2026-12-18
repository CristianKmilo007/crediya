import { solicitudDePrueba } from '@/testing/pruebas';

import { esFiltroBandeja, MOTIVO_MAXIMO, ordenarBandeja, validarMotivo } from './bandeja.model';

describe('ordenarBandeja', () => {
  it('las pendientes van de la más antigua a la más reciente, como una fila de espera', () => {
    const nueva = solicitudDePrueba({ id: 'c', creadaEn: '2026-12-18T15:00:00.123456Z' });
    const vieja = solicitudDePrueba({ id: 'a', creadaEn: '2026-12-16T09:00:00.123456Z' });
    const media = solicitudDePrueba({ id: 'b', creadaEn: '2026-12-17T09:00:00.123456Z' });

    const ordenadas = ordenarBandeja([nueva, vieja, media], 'PENDIENTE');

    expect(ordenadas.map((s) => s.id)).toEqual(['a', 'b', 'c']);
  });

  it.each(['APROBADA', 'RECHAZADA'] as const)(
    'las %s van de la resuelta más reciente a la más antigua (por resueltaEn, no por creadaEn)',
    (estado) => {
      const a = solicitudDePrueba({
        id: 'a',
        estado,
        creadaEn: '2026-12-01T09:00:00Z',
        resueltaEn: '2026-12-10T09:00:00Z',
      });
      const b = solicitudDePrueba({
        id: 'b',
        estado,
        creadaEn: '2026-12-15T09:00:00Z', // creada después, pero resuelta antes
        resueltaEn: '2026-12-05T09:00:00Z',
      });
      const c = solicitudDePrueba({
        id: 'c',
        estado,
        creadaEn: '2026-12-02T09:00:00Z',
        resueltaEn: '2026-12-17T09:00:00.987654Z',
      });

      expect(ordenarBandeja([a, b, c], estado).map((s) => s.id)).toEqual(['c', 'a', 'b']);
    },
  );

  it('una resuelta sin resueltaEn usa creadaEn, y el id desempata para que el orden sea estable', () => {
    const x = solicitudDePrueba({ id: 'x', estado: 'APROBADA', resueltaEn: null });
    const y = solicitudDePrueba({ id: 'y', estado: 'APROBADA', resueltaEn: null });

    expect(ordenarBandeja([y, x], 'APROBADA').map((s) => s.id)).toEqual(['x', 'y']);
  });

  it('no modifica el arreglo recibido', () => {
    const lista = [
      solicitudDePrueba({ id: 'b', creadaEn: '2026-12-18T00:00:00Z' }),
      solicitudDePrueba({ id: 'a', creadaEn: '2026-12-01T00:00:00Z' }),
    ];
    ordenarBandeja(lista, 'PENDIENTE');
    expect(lista.map((s) => s.id)).toEqual(['b', 'a']);
  });
});

describe('validarMotivo', () => {
  it('rechaza un motivo vacío o solo de espacios', () => {
    expect(validarMotivo('')).toBe('vacio');
    expect(validarMotivo('   \n\t ')).toBe('vacio');
  });

  it('acepta hasta 500 caracteres y rechaza 501', () => {
    expect(validarMotivo('a'.repeat(MOTIVO_MAXIMO))).toBeNull();
    expect(validarMotivo('a'.repeat(MOTIVO_MAXIMO + 1))).toBe('largo');
  });

  it('acepta un motivo normal', () => {
    expect(validarMotivo('Ingresos no verificables')).toBeNull();
  });
});

describe('esFiltroBandeja', () => {
  it('reconoce los tres estados y nada más (ni la cadena vacía del toggle apagado)', () => {
    expect(['PENDIENTE', 'APROBADA', 'RECHAZADA'].every(esFiltroBandeja)).toBe(true);
    expect(esFiltroBandeja('')).toBe(false);
    expect(esFiltroBandeja('CANCELADA')).toBe(false);
  });
});
