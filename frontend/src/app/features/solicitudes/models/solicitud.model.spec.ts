import {
  leerParametroNumerico,
  porcentajeDeIngresos,
  repartirDetalles,
  superaCapacidadDePago,
  valoresIniciales,
} from './solicitud.model';
import { montoValido } from '@/features/simulador/models/simulacion.model';

describe('porcentajeDeIngresos y superaCapacidadDePago', () => {
  it('calcula qué parte de los ingresos ocupa la cuota', () => {
    expect(porcentajeDeIngresos(519_348.94, 3_000_000)).toBeCloseTo(17.31, 2);
    expect(porcentajeDeIngresos(500_000, null)).toBeNull();
    expect(porcentajeDeIngresos(500_000, 0)).toBeNull();
  });

  it('el 30 % exacto todavía es pagable y un centavo más ya no (misma regla que el dominio)', () => {
    expect(superaCapacidadDePago(1_500_000, 5_000_000)).toBe(false);
    expect(superaCapacidadDePago(1_500_000.01, 5_000_000)).toBe(true);
    expect(superaCapacidadDePago(1_384_212.91, 3_000_000)).toBe(true);
    expect(superaCapacidadDePago(519_348.94, 3_000_000)).toBe(false);
  });

  it('sin ingresos válidos no advierte', () => {
    expect(superaCapacidadDePago(9_999_999, null)).toBe(false);
    expect(superaCapacidadDePago(9_999_999, -5)).toBe(false);
  });
});

describe('prellenado desde la query string', () => {
  it('acepta enteros dentro de los rangos de negocio', () => {
    expect(valoresIniciales('5000000', '12')).toEqual({ monto: 5_000_000, plazoMeses: 12 });
  });

  it.each([undefined, null, '', '   ', 'abc', '999999', '50000001', '1500000.5', '1e7x'])(
    'ignora el monto %j',
    (texto) => {
      expect(valoresIniciales(texto, '12').monto).toBeNull();
    },
  );

  it.each(['5', '61', '12.5', 'doce', '-6'])('ignora el plazo %j', (texto) => {
    expect(valoresIniciales('5000000', texto).plazoMeses).toBeNull();
  });

  it('cada parámetro se valida por separado', () => {
    expect(valoresIniciales('abc', '24')).toEqual({ monto: null, plazoMeses: 24 });
    expect(leerParametroNumerico('2000000', montoValido)).toBe(2_000_000);
  });
});

describe('repartirDetalles', () => {
  it('asigna al campo los detalles con formato "campo: mensaje" y el resto va a los generales', () => {
    const resultado = repartirDetalles([
      'monto: debe ser mayor que cero',
      'ingresosMensuales: valor numérico fuera de rango',
      'Revise la sintaxis y los tipos de los campos',
      'otroCampo: no existe en el formulario',
    ]);
    expect(resultado.porCampo).toEqual({
      monto: 'debe ser mayor que cero',
      ingresosMensuales: 'valor numérico fuera de rango',
    });
    expect(resultado.generales).toEqual([
      'Revise la sintaxis y los tipos de los campos',
      'otroCampo: no existe en el formulario',
    ]);
  });

  it('une varios mensajes del mismo campo', () => {
    expect(repartirDetalles(['plazoMeses: a', 'plazoMeses: b']).porCampo).toEqual({
      plazoMeses: 'a b',
    });
  });
});
