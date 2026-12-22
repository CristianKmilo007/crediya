import { nombreTipoTarjeta, vencimientoCorto } from './tarjeta.model';

describe('tarjeta.model', () => {
  it('vencimientoCorto arma "MM/AA" con el mes de dos cifras y acepta el año con dos o cuatro cifras', () => {
    expect(vencimientoCorto({ mesVencimiento: 4, anioVencimiento: 2029 })).toBe('04/29');
    expect(vencimientoCorto({ mesVencimiento: 12, anioVencimiento: 31 })).toBe('12/31');
  });

  it('vencimientoCorto devuelve null si falta el mes o el año', () => {
    expect(vencimientoCorto({ mesVencimiento: null, anioVencimiento: 2029 })).toBeNull();
    expect(vencimientoCorto({ mesVencimiento: 4, anioVencimiento: null })).toBeNull();
  });

  it('nombreTipoTarjeta traduce crédito y débito y deja pasar lo desconocido como null', () => {
    expect(nombreTipoTarjeta('credit')).toBe('Crédito');
    expect(nombreTipoTarjeta('DEBIT')).toBe('Débito');
    expect(nombreTipoTarjeta('prepago')).toBeNull();
    expect(nombreTipoTarjeta(null)).toBeNull();
  });
});
