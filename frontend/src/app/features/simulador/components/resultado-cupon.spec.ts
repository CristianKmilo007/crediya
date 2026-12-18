import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Simulacion } from '../models/simulacion.model';
import { ResultadoCuponComponent } from './resultado-cupon';

/** Una simulación mínima: solo importan los valores que el cupón dibuja. */
function simulacion(cuotaMensual: number): Simulacion {
  return {
    monto: 10_000_000,
    plazoMeses: 24,
    tasaEfectivaAnual: 0.2,
    tasaMensual: 0.0153,
    cuotaMensual,
    totalAPagar: cuotaMensual * 24,
  } as Simulacion;
}

describe('ResultadoCuponComponent (animación de entrada)', () => {
  function crear() {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(ResultadoCuponComponent);
    fixture.detectChanges();
    return fixture;
  }
  const bloque = (fixture: ReturnType<typeof crear>) =>
    (fixture.nativeElement as HTMLElement).querySelector('[data-testid=resultado]');

  it('sin resultado muestra esqueletos y no hay bloque que animar', () => {
    const fixture = crear();
    expect(bloque(fixture)).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
  });

  it('el bloque nace con el primer resultado y los recálculos lo reutilizan: no se vuelve a animar', () => {
    const fixture = crear();

    fixture.componentRef.setInput('simulacion', simulacion(519_348.94));
    fixture.detectChanges();
    const primero = bloque(fixture);
    expect(primero?.textContent).toContain('519.348,94');

    // Mover un deslizador recalcula: cambia el valor, pero el elemento (y por tanto su animación) es el mismo.
    fixture.componentRef.setInput('cargando', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('simulacion', simulacion(600_000));
    fixture.componentRef.setInput('cargando', false);
    fixture.detectChanges();

    expect(bloque(fixture)).toBe(primero);
    expect(bloque(fixture)?.textContent).toContain('600.000');
  });
});
