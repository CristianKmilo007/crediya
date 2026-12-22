import { TestBed } from '@angular/core/testing';

import { SimuladorControlesComponent } from './simulador-controles';

describe('SimuladorControlesComponent', () => {
  function crear() {
    const fixture = TestBed.createComponent(SimuladorControlesComponent);
    fixture.componentRef.setInput('monto', 10_000_000);
    fixture.componentRef.setInput('plazo', 24);
    fixture.detectChanges();
    const montos: number[] = [];
    fixture.componentInstance.montoCambia.subscribe((m) => montos.push(m));
    const raiz = fixture.nativeElement as HTMLElement;
    const campo = raiz.querySelector<HTMLInputElement>('#simulador-monto')!;
    const escribir = (valor: string) => {
      campo.value = valor;
      campo.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    return { raiz, campo, montos, escribir };
  }

  it('emite el monto escrito cuando es válido', () => {
    const { montos, escribir, raiz } = crear();
    escribir('2500000');
    expect(montos).toEqual([2_500_000]);
    expect(raiz.querySelector('[role=alert]')).toBeNull();
  });

  it('muestra el monto con puntos de miles', () => {
    expect(crear().campo.value).toBe('10.000.000');
  });

  it('no deja letras ni signos en el monto', () => {
    const { campo, montos, escribir, raiz } = crear();
    escribir('-2500000e');
    expect(campo.value).toBe('2.500.000');
    expect(montos).toEqual([2_500_000]);
    expect(raiz.querySelector('[role=alert]')).toBeNull();
  });

  it.each(['500', '60000000', ''])('no emite "%s" y explica el rango permitido', (valor) => {
    const { montos, escribir, raiz } = crear();
    escribir(valor);
    expect(montos).toEqual([]);
    expect(raiz.querySelector('[role=alert]')?.textContent).toContain(
      'entre $1.000.000,00 y $50.000.000,00',
    );
  });

  it('muestra el plazo actual en meses', () => {
    const { raiz } = crear();
    expect(raiz.textContent).toContain('24 meses');
  });
});
