import { ComponentFixture, TestBed } from '@angular/core/testing';

import '@/testing/pruebas';

import {
  analizarInstante,
  fechaCorta,
  fechaExacta,
  fechaRelativa,
  fechaSolaCorta,
  fechaSolaLarga,
  hoyEnBogota,
} from './fecha';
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

describe('analizarInstante', () => {
  const BASE = Date.parse('2026-12-18T14:30:00.000Z');

  it('normaliza 6 dígitos de fracción (los de Postgres) a milisegundos', () => {
    expect(analizarInstante('2026-12-18T14:30:00.123456Z')).toBe(BASE + 123);
  });

  it('normaliza 9 dígitos de fracción', () => {
    expect(analizarInstante('2026-12-18T14:30:00.123456789Z')).toBe(BASE + 123);
  });

  it('trunca en vez de redondear, para no pasar al segundo siguiente', () => {
    expect(analizarInstante('2026-12-18T14:30:00.999999Z')).toBe(BASE + 999);
  });

  it('completa fracciones cortas y acepta instantes sin fracción', () => {
    expect(analizarInstante('2026-12-18T14:30:00.5Z')).toBe(BASE + 500);
    expect(analizarInstante('2026-12-18T14:30:00Z')).toBe(BASE);
  });

  it('conserva el desfase horario después de la fracción', () => {
    expect(analizarInstante('2026-12-18T09:30:00.123456-05:00')).toBe(BASE + 123);
  });

  it('devuelve NaN con texto que no es una fecha', () => {
    expect(analizarInstante('no es una fecha')).toBeNaN();
  });
});

describe('fechas sin hora', () => {
  it('muestran el mismo día que envía la API, sin correrlo por la zona horaria', () => {
    expect(fechaSolaCorta('2027-01-18')).toBe('18 ene 2027');
    expect(fechaSolaLarga('2027-01-18')).toBe('18 de enero de 2027');
    // Primer día del año y del mes: los que más se corren al pasar por UTC−5.
    expect(fechaSolaCorta('2027-01-01')).toBe('1 ene 2027');
    expect(fechaSolaCorta('2027-03-01')).toBe('1 mar 2027');
  });

  it('rechazan texto que no es una fecha o un día que no existe', () => {
    expect(fechaSolaCorta('2027-02-31')).toBe('');
    expect(fechaSolaCorta('18/01/2027')).toBe('');
    expect(fechaSolaCorta('2027-01-18T00:00:00Z')).toBe('');
    expect(fechaSolaLarga('')).toBe('');
  });

  it('hoyEnBogota respeta el límite del día: 2 a. m. UTC todavía es el día anterior en Bogotá', () => {
    // 2026-12-19T02:00Z = 18 de diciembre, 9:00 p. m. en Bogotá.
    expect(hoyEnBogota(Date.parse('2026-12-19T02:00:00Z'))).toBe('2026-12-18');
    // 05:00 UTC es la medianoche de Bogotá: ya es el 19.
    expect(hoyEnBogota(Date.parse('2026-12-19T05:00:00Z'))).toBe('2026-12-19');
    expect(hoyEnBogota(Date.parse('2026-12-19T04:59:59Z'))).toBe('2026-12-18');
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
