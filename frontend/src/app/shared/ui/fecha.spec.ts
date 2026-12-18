import { ComponentFixture, TestBed } from '@angular/core/testing';

import '@/testing/pruebas';

import { fechaCorta, fechaExacta, fechaRelativa } from './fecha';
import { FechaRelativaComponent } from './fecha-relativa';

const AHORA = Date.parse('2026-12-18T14:30:00Z');
/** Instante que ocurrió hace `ms` milisegundos respecto de AHORA, en ISO-8601. */
const hace = (ms: number) => new Date(AHORA - ms).toISOString();
const MINUTO = 60_000;
const HORA = 60 * MINUTO;
const DIA = 24 * HORA;

describe('fechaExacta y fechaCorta', () => {
  it('muestran la hora de Colombia (UTC−5), no la del navegador', () => {
    expect(fechaExacta('2026-12-18T14:30:00Z')).toMatch(/^18 de diciembre de 2026, 9:30 /);
    // 02:00 UTC del 19 todavía es el 18 a las 9:00 p. m. en Bogotá.
    expect(fechaExacta('2026-12-19T02:00:00Z')).toMatch(/^18 de diciembre de 2026, 9:00 /);
    expect(fechaCorta('2026-12-19T02:00:00Z')).toBe('18 dic 2026');
  });

  it('aceptan fracciones de segundo de varios dígitos', () => {
    expect(fechaExacta('2026-12-18T14:30:00.123456Z')).toMatch(/^18 de diciembre de 2026, 9:30 /);
  });

  it('devuelven texto vacío con una fecha inválida', () => {
    expect(fechaExacta('no es una fecha')).toBe('');
    expect(fechaCorta('')).toBe('');
  });
});

describe('fechaRelativa', () => {
  it.each([
    [5_000, 'hace unos segundos'],
    [MINUTO, 'hace 1 minuto'],
    [5 * MINUTO, 'hace 5 minutos'],
    [59 * MINUTO, 'hace 59 minutos'],
    [HORA, 'hace 1 hora'],
    [3 * HORA, 'hace 3 horas'],
    [DIA, 'hace 1 día'],
    [12 * DIA, 'hace 12 días'],
  ])('hace %i ms → %s', (ms, esperado) => {
    expect(fechaRelativa(hace(ms), AHORA)).toBe(esperado);
  });

  it('pasados 30 días muestra la fecha corta', () => {
    expect(fechaRelativa(hace(45 * DIA), AHORA)).toBe('3 nov 2026');
  });

  it('un evento "en el futuro" por un reloj atrasado se trata como reciente', () => {
    expect(fechaRelativa(new Date(AHORA + 30_000).toISOString(), AHORA)).toBe('hace unos segundos');
  });

  it('acepta fracciones de segundo y rechaza texto inválido', () => {
    expect(fechaRelativa('2026-12-18T14:24:30.987654Z', AHORA)).toBe('hace 5 minutos');
    expect(fechaRelativa('ayer', AHORA)).toBe('');
  });
});

describe('FechaRelativaComponent', () => {
  let fixture: ComponentFixture<FechaRelativaComponent>;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(AHORA);
    fixture = TestBed.createComponent(FechaRelativaComponent);
  });
  afterEach(() => vi.useRealTimers());

  it('muestra el texto relativo, la fecha exacta en el title y para lectores de pantalla', () => {
    fixture.componentRef.setInput('instante', '2026-12-18T14:24:30.987654Z');
    fixture.detectChanges();

    const tiempo = (fixture.nativeElement as HTMLElement).querySelector('time')!;
    expect(tiempo.getAttribute('datetime')).toBe('2026-12-18T14:24:30.987654Z');
    expect(tiempo.getAttribute('title')).toMatch(/^18 de diciembre de 2026, 9:24 /);
    expect(tiempo.firstChild?.textContent).toBe('hace 5 minutos');
    expect(tiempo.querySelector('.sr-only')?.textContent).toContain(
      '18 de diciembre de 2026, 9:24',
    );
  });
});
