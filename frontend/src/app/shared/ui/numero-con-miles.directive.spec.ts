import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { aNumero, aTexto, NumeroConMilesDirective } from './numero-con-miles.directive';

/** Campo mínimo que anota lo que leería un formulario en cada evento `input`. */
@Component({
  imports: [NumeroConMilesDirective],
  template: `<input #campo type="text" appNumeroConMiles (input)="leidos.push(campo.value)" />`,
})
class AnfitrionComponent {
  readonly leidos: string[] = [];
}

describe('NumeroConMilesDirective', () => {
  function crear() {
    const fixture = TestBed.createComponent(AnfitrionComponent);
    fixture.detectChanges();
    const campo = (fixture.nativeElement as HTMLElement).querySelector('input')!;
    /** Deja el campo como queda justo después de la acción del usuario, y lanza el evento del navegador. */
    const recibir = (valor: string, inputType: string, cursor = valor.length) => {
      campo.value = valor;
      campo.setSelectionRange(cursor, cursor);
      campo.dispatchEvent(new InputEvent('input', { inputType }));
    };
    return { campo, recibir, leidos: fixture.componentInstance.leidos };
  }

  it.each(['1000e', '1000-', '+1000', '1.000.', '1.000,', '10 00', '1000ñ', '01000', '1.000'])(
    'al teclear, "%s" queda en 1.000 y así lo lee el formulario',
    (valor) => {
      const { campo, recibir, leidos } = crear();
      recibir(valor, 'insertText');
      expect(campo.value).toBe('1.000');
      expect(leidos).toEqual(['1.000']);
    },
  );

  it('unos centavos tecleados se notan: el monto crece a la vista', () => {
    const { campo, recibir } = crear();
    recibir('2.500.000,', 'insertText');
    expect(campo.value).toBe('2.500.000');
    recibir('2.500.0005', 'insertText');
    expect(campo.value).toBe('25.000.005');
  });

  it.each([
    ['$1.500.000,00', '1.500.000'],
    ['1,500,000.00 COP', '1.500.000'],
    ['$ 1500000', '1.500.000'],
    ['-2000000', '2.000.000'],
    ['12,5 meses', '12'],
    ['abc', ''],
  ])('al pegar "%s" deja "%s"', (pegado, esperado) => {
    const { campo, recibir } = crear();
    recibir(pegado, 'insertFromPaste');
    expect(campo.value).toBe(esperado);
  });

  it('al borrar un dígito reacomoda los puntos y no se lleva los demás', () => {
    const { campo, recibir } = crear();
    recibir('1.500.00', 'deleteContentBackward');
    expect(campo.value).toBe('150.000');
  });

  it('el cursor se queda junto al dígito que se escribió', () => {
    const { campo, recibir } = crear();
    recibir('12.000', 'insertText', 2);
    expect(campo.selectionStart).toBe(2);
    recibir('912.000', 'insertText', 1);
    recibir('9512.000', 'insertText', 2);
    expect(campo.value).toBe('9.512.000');
    expect(campo.selectionStart).toBe(3);
  });

  it('Suprimir pasa por encima de un punto de miles', () => {
    const { campo, recibir } = crear();
    recibir('1000', 'deleteContentForward', 1);
    expect(campo.value).toBe('1.000');
    expect(campo.selectionStart).toBe(2);
  });

  it('convierte entre el texto del campo y el número', () => {
    expect(aNumero('5.000.000')).toBe(5_000_000);
    expect(aNumero(' 12 ')).toBe(12);
    expect(aNumero('')).toBeNull();
    expect(aNumero('abc')).toBeNull();
    expect(aTexto(5_000_000)).toBe('5.000.000');
    expect(aTexto(24)).toBe('24');
    expect(aTexto(null)).toBe('');
  });
});
