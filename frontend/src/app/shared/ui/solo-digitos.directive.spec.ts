import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SoloDigitosDirective } from './solo-digitos.directive';

/** Campo mínimo que anota lo que leería un formulario en cada evento `input`. */
@Component({
  imports: [SoloDigitosDirective],
  template: `<input #campo type="text" appSoloDigitos (input)="leidos.push(campo.value)" />`,
})
class AnfitrionComponent {
  readonly leidos: string[] = [];
}

describe('SoloDigitosDirective', () => {
  function crear() {
    const fixture = TestBed.createComponent(AnfitrionComponent);
    fixture.detectChanges();
    const campo = (fixture.nativeElement as HTMLElement).querySelector('input')!;
    /** Deja el campo como queda justo después de teclear o pegar, y lanza el evento del navegador. */
    const recibir = (valor: string, inputType: string, cursor = valor.length) => {
      campo.value = valor;
      campo.setSelectionRange(cursor, cursor);
      campo.dispatchEvent(new InputEvent('input', { inputType }));
    };
    return { campo, recibir, leidos: fixture.componentInstance.leidos };
  }

  it.each(['10e', '10-', '+10', '10.', '10,', '1 0', '10ñ', '10'])(
    'al teclear, "%s" queda en 10 y así lo lee el formulario',
    (valor) => {
      const { campo, recibir, leidos } = crear();
      recibir(valor, 'insertText');
      expect(campo.value).toBe('10');
      expect(leidos).toEqual(['10']);
    },
  );

  it.each([
    ['$1.500.000,00', '1500000'],
    ['1,500,000.00 COP', '1500000'],
    ['$ 1.500.000', '1500000'],
    ['-2000000', '2000000'],
    ['12,5 meses', '12'],
    ['abc', ''],
  ])('al pegar "%s" deja "%s"', (pegado, esperado) => {
    const { campo, recibir } = crear();
    recibir(pegado, 'insertFromPaste');
    expect(campo.value).toBe(esperado);
  });

  it('un punto tecleado cerca del final no se lleva los dígitos que siguen', () => {
    const { campo, recibir } = crear();
    recibir('150000.0', 'insertText', 7);
    expect(campo.value).toBe('1500000');
  });

  it('el cursor se queda donde se estaba escribiendo', () => {
    const { campo, recibir } = crear();
    recibir('1e000', 'insertText', 2);
    expect(campo.value).toBe('1000');
    expect(campo.selectionStart).toBe(1);
  });
});
