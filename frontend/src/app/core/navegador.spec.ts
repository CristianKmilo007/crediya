import { TestBed } from '@angular/core/testing';

import { esUrlHttps, NAVEGADOR } from './navegador';

describe('esUrlHttps', () => {
  it('acepta direcciones absolutas https', () => {
    expect(esUrlHttps('https://sandbox-dashboard.openpay.co/paynet-pdf/abc')).toBe(true);
    expect(esUrlHttps('HTTPS://openpay.co/pago?x=1')).toBe(true);
  });

  it.each([
    ['http', 'http://openpay.co/pago'],
    ['javascript', 'javascript:alert(1)'],
    ['data', 'data:text/html,<script>alert(1)</script>'],
    ['una ruta relativa', '/creditos/pagos/1'],
    ['una dirección de protocolo relativo', '//openpay.co/pago'],
    ['una dirección sin protocolo', 'openpay.co/pago'],
    ['una dirección con usuario incrustado', 'https://user@evil.com/x'],
    ['una dirección con usuario y clave incrustados', 'https://u:p@host/x'],
    ['texto vacío', ''],
    ['null', null],
    ['undefined', undefined],
  ])('rechaza %s', (_nombre, url) => {
    expect(esUrlHttps(url)).toBe(false);
  });
});

describe('NAVEGADOR', () => {
  it('por defecto está disponible y expone irA (la prueba no lo invoca para no salir de la página)', () => {
    const navegador = TestBed.inject(NAVEGADOR);
    expect(typeof navegador.irA).toBe('function');
  });
});
