import { TestBed } from '@angular/core/testing';

import { EstadoSolicitudBadgeComponent, presentarEstadoSolicitud } from './estado-solicitud-badge';

describe('presentarEstadoSolicitud', () => {
  it.each([
    ['PENDIENTE', 'En revisión', 'secondary'],
    ['APROBADA', 'Aprobada', 'default'],
    ['RECHAZADA', 'Rechazada', 'destructive'],
  ])('%s → "%s" (%s)', (estado, etiqueta, tipo) => {
    expect(presentarEstadoSolicitud(estado)).toEqual({ etiqueta, tipo });
  });

  it('un estado desconocido se muestra tal cual en vez de romper', () => {
    expect(presentarEstadoSolicitud('EN_COMITE')).toEqual({
      etiqueta: 'EN_COMITE',
      tipo: 'outline',
    });
  });
});

describe('EstadoSolicitudBadgeComponent', () => {
  it('dibuja el texto del estado dentro de un badge de Zard con la variante correspondiente', () => {
    const fixture = TestBed.createComponent(EstadoSolicitudBadgeComponent);
    fixture.componentRef.setInput('estado', 'RECHAZADA');
    fixture.detectChanges();

    const badge = (fixture.nativeElement as HTMLElement).querySelector('z-badge')!;
    expect(badge.textContent?.trim()).toBe('Rechazada');
    expect(badge.getAttribute('data-variant')).toBe('destructive');
  });
});
