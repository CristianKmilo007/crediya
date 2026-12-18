import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { cuotasDePrueba } from '@/testing/pruebas';

import { SITUACION_CUOTA } from '../models/credito.model';
import { CuponCuotaComponent } from './cupon-cuota';
import { TalonarioComponent } from './talonario';

/** Anfitrión mínimo para pintar un cupón compacto con una situación dada. */
@Component({
  imports: [CuponCuotaComponent],
  template: `<app-cupon-cuota [cuota]="cuota" [situacion]="situacion" />`,
})
class AnfitrionCupon {
  cuota = { ...cuotasDePrueba(12, 0)[8], fechaVencimiento: '2027-09-18' };
  situacion = SITUACION_CUOTA.AL_DIA;
}

/**
 * Cupones compactos del talonario: jsdom no calcula el diseño, así que se comprueban las clases que garantizan
 * lo que se vio en el navegador (celdas iguales y la fecha sin saltos de línea desparejos).
 */
describe('CuponCuotaComponent (diseño)', () => {
  function pintar() {
    const fixture = TestBed.createComponent(AnfitrionCupon);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('llena su celda: el anfitrión y el cuerpo del cupón miden el alto completo', () => {
    const raiz = pintar();
    expect(raiz.querySelector('app-cupon-cuota')?.classList).toContain('h-full');
    expect(raiz.querySelector('.cupon-cuota')?.classList).toContain('h-full');
    expect(raiz.querySelector('.cupon-cuota-cuerpo')?.classList).toContain('h-full');
  });

  it('"Vence el" va en su propia línea y la fecha no se parte ("sept" incluido)', () => {
    const raiz = pintar();
    const vence = raiz.querySelector('[data-testid=vence]')!;
    expect(vence.querySelector('span.block')?.textContent).toBe('Vence el');
    const fecha = vence.querySelector('time')!;
    expect(fecha.classList).toContain('whitespace-nowrap');
    expect(fecha.textContent?.trim()).toBe('18 sept 2027');
  });
});

describe('TalonarioComponent (cuadrícula de cupones)', () => {
  it('cada cupón compacto va en una celda que ocupa el alto de su fila', () => {
    const fixture = TestBed.createComponent(TalonarioComponent);
    fixture.componentRef.setInput('cuotas', cuotasDePrueba(6, 1));
    fixture.componentRef.setInput('hoy', '2027-01-20');
    fixture.detectChanges();

    const celdas = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'ul[aria-label="Cuotas del crédito"] > li',
    );
    expect(celdas).toHaveLength(5);
    celdas.forEach((celda) => expect(celda.classList).toContain('h-full'));
  });
});
