import { TestBed } from '@angular/core/testing';

import { cuotasDePrueba } from '@/testing/pruebas';

import { Pasarela } from '../models/credito.model';
import { AYUDA_PAGO_OPENPAY, AYUDA_PAGO_SIMULADO, TalonarioComponent } from './talonario';

/** Pista bajo el botón "Pagar cuota" del talonario según la pasarela activa. */
describe('TalonarioComponent (pista de pago)', () => {
  /** Pinta el talonario con una próxima cuota por pagar y la pasarela dada; devuelve el texto de la pista. */
  function pista(pasarela?: Pasarela | null): string | null {
    const fixture = TestBed.createComponent(TalonarioComponent);
    fixture.componentRef.setInput('cuotas', cuotasDePrueba(6, 2));
    fixture.componentRef.setInput('hoy', '2027-02-20');
    if (pasarela !== undefined) {
      fixture.componentRef.setInput('pasarela', pasarela);
    }
    fixture.detectChanges();
    const el = (fixture.nativeElement as HTMLElement).querySelector('[data-testid=ayuda-pago]');
    return el === null ? null : (el.textContent ?? '').replace(/\s+/g, ' ').trim();
  }

  it('con la pasarela simulada explica que el pago es simulado', () => {
    expect(pista('simulada')).toBe(AYUDA_PAGO_SIMULADO);
    expect(AYUDA_PAGO_SIMULADO).toBe('El pago es simulado: no se piden datos de tarjeta ni de cuenta.');
  });

  it('con Openpay nombra las tres formas de pago, la pasarela y el modo de prueba', () => {
    const texto = pista('openpay');
    expect(texto).toBe(AYUDA_PAGO_OPENPAY);
    expect(texto).toContain('Tarjeta, PSE o efectivo');
    expect(texto).toContain('Openpay');
    expect(texto).toContain('modo de prueba');
    expect(texto).not.toContain('simulado');
    // Una tarjeta guardada se cobra sin ir a la página de Openpay: la pista no debe prometer esa página.
    expect(texto).not.toContain('página');
  });

  it('con la pasarela desconocida (null) no muestra ninguna pista', () => {
    expect(pista(null)).toBeNull();
  });

  it('sin indicar la pasarela tampoco muestra pista (el valor por defecto es null)', () => {
    expect(pista()).toBeNull();
  });
});
