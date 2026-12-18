import { TestBed } from '@angular/core/testing';

import { EstadoCreditoBadgeComponent, presentarEstadoCredito } from './estado-credito-badge';

describe('presentarEstadoCredito', () => {
  it.each([
    ['VIGENTE', 'Vigente', 'default'],
    ['PAGADO', 'Pagado', 'secondary'],
  ])('%s → "%s" (%s)', (estado, etiqueta, tipo) => {
    expect(presentarEstadoCredito(estado)).toEqual({ etiqueta, tipo });
  });

  it('un estado desconocido se muestra tal cual en vez de romper', () => {
    expect(presentarEstadoCredito('EN_MORA')).toEqual({ etiqueta: 'EN_MORA', tipo: 'outline' });
  });
});

describe('EstadoCreditoBadgeComponent', () => {
  it('dibuja el texto del estado dentro de un badge de Zard con la variante correspondiente', () => {
    const fixture = TestBed.createComponent(EstadoCreditoBadgeComponent);
    fixture.componentRef.setInput('estado', 'PAGADO');
    fixture.detectChanges();

    const badge = (fixture.nativeElement as HTMLElement).querySelector('z-badge')!;
    expect(badge.textContent?.trim()).toBe('Pagado');
    expect(badge.getAttribute('data-variant')).toBe('secondary');
  });
});
