import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { notificacionDePrueba } from '@/testing/pruebas';

import { NotificacionesPage } from './notificaciones-page';

describe('NotificacionesPage', () => {
  const AHORA = Date.parse('2026-12-18T14:30:00Z');
  let fixture: ComponentFixture<NotificacionesPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const peticion = () => backend.expectOne('/api/notificaciones');
  const boton = () =>
    [...raiz().querySelectorAll('button')].find((b) => b.textContent?.includes('Actualizar'))!;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(AHORA);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn() } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(NotificacionesPage);
    fixture.detectChanges();
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
  });

  it('muestra esqueletos y el botón "Actualizar" ocupado mientras carga', () => {
    expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
    expect(boton().getAttribute('aria-busy')).toBe('true');
    peticion().flush([]);
  });

  it('el estado de carga es una región status con texto para lectores de pantalla', () => {
    const carga = (fixture.nativeElement as HTMLElement).querySelector('[role=status]');
    expect(carga?.textContent).toContain('Cargando sus notificaciones');
    expect(carga?.querySelector('.sr-only')).not.toBeNull();
    peticion().flush([]);
  });

  it('dibuja un icono por tipo, el título del tipo y el mensaje', () => {
    peticion().flush([
      notificacionDePrueba({ id: '1', tipo: 'SOLICITUD_APROBADA' }),
      notificacionDePrueba({
        id: '2',
        tipo: 'SOLICITUD_RECHAZADA',
        mensaje: 'Su solicitud fue rechazada.',
      }),
      notificacionDePrueba({
        id: '3',
        tipo: 'CREDITO_DESEMBOLSADO',
        mensaje: 'Crédito desembolsado.',
      }),
      notificacionDePrueba({ id: '4', tipo: 'PAGO_APLICADO', mensaje: 'Pago aplicado.' }),
      notificacionDePrueba({ id: '5', tipo: 'TIPO_NUEVO', mensaje: 'Algo ocurrió.' }),
    ]);
    fixture.detectChanges();

    const items = [...raiz().querySelectorAll('li')];
    expect(items).toHaveLength(5);
    const titulos = items.map((li) => li.querySelector('h2')?.textContent?.trim());
    expect(titulos).toEqual([
      'Solicitud aprobada',
      'Solicitud rechazada',
      'Crédito desembolsado',
      'Pago aplicado',
      'Notificación',
    ]);
    // Un icono distinto por tipo, con la campana para los tipos que el frontend no conoce.
    const iconos = items.map(
      (li) =>
        li.querySelector('ng-icon')?.getAttribute('name') ??
        li.querySelector('ng-icon svg')?.outerHTML,
    );
    expect(new Set(iconos).size).toBe(5);
    expect(items[1].querySelector('span')?.className).toContain('text-destructive');
  });

  it('muestra el mensaje como texto plano: el HTML no se interpreta', () => {
    peticion().flush([
      notificacionDePrueba({ mensaje: '<img src=x onerror="alert(1)"><b>negrita</b> $1.000,00' }),
    ]);
    fixture.detectChanges();

    const mensaje = raiz().querySelector('[data-testid=mensaje]')!;
    expect(mensaje.textContent?.trim()).toBe(
      '<img src=x onerror="alert(1)"><b>negrita</b> $1.000,00',
    );
    expect(mensaje.querySelector('img, b')).toBeNull();
  });

  it('muestra la fecha relativa y la exacta (hora de Colombia) al pasar el cursor y para lectores de pantalla', () => {
    peticion().flush([notificacionDePrueba({ ocurridoEn: '2026-12-18T14:24:30.987654Z' })]);
    fixture.detectChanges();

    const tiempo = raiz().querySelector('time')!;
    expect(tiempo.textContent).toContain('hace 5 minutos');
    expect(tiempo.getAttribute('title')).toMatch(/^18 de diciembre de 2026, 9:24 /);
    expect(tiempo.querySelector('.sr-only')?.textContent).toContain('9:24');
  });

  it('sin notificaciones muestra el estado vacío', () => {
    peticion().flush([]);
    fixture.detectChanges();
    expect(raiz().querySelector('z-empty')?.textContent).toContain('No tiene notificaciones.');
    expect(raiz().querySelector('ul')).toBeNull();
  });

  it('"Actualizar" vuelve a pedir la lista, sin sondeo automático, y conserva la anterior mientras tanto', () => {
    peticion().flush([notificacionDePrueba({ id: '1', mensaje: 'Primera.' })]);
    fixture.detectChanges();
    vi.advanceTimersByTime(10 * 60_000);
    backend.expectNone('/api/notificaciones'); // sin polling

    boton().click();
    fixture.detectChanges();
    expect(boton().getAttribute('aria-busy')).toBe('true');
    expect(raiz().textContent).toContain('Primera.');

    peticion().flush([
      notificacionDePrueba({ id: '2', mensaje: 'Nueva.' }),
      notificacionDePrueba({ id: '1', mensaje: 'Primera.' }),
    ]);
    fixture.detectChanges();
    expect(raiz().querySelectorAll('li')).toHaveLength(2);
    expect(raiz().querySelector('li')?.textContent).toContain('Nueva.');
    expect(boton().getAttribute('aria-busy')).toBe('false');
  });

  describe('animación de las notificaciones que llegan', () => {
    const marcadas = () =>
      [...raiz().querySelectorAll('li[data-nueva]')].map(
        (li) => li.querySelector('[data-testid=mensaje]')?.textContent?.trim(),
      );

    it('la primera carga no anima nada: lo que ya estaba al abrir la pantalla aparece quieto', () => {
      peticion().flush([
        notificacionDePrueba({ id: '1', mensaje: 'Primera.' }),
        notificacionDePrueba({ id: '2', mensaje: 'Segunda.' }),
      ]);
      fixture.detectChanges();

      expect(raiz().querySelectorAll('li')).toHaveLength(2);
      expect(marcadas()).toEqual([]);
    });

    it('"Actualizar" anima solo las notificaciones que no estaban en la lista anterior', () => {
      peticion().flush([
        notificacionDePrueba({ id: '1', mensaje: 'Primera.' }),
        notificacionDePrueba({ id: '2', mensaje: 'Segunda.' }),
      ]);
      fixture.detectChanges();

      boton().click();
      fixture.detectChanges();
      peticion().flush([
        notificacionDePrueba({ id: '3', mensaje: 'Tercera.' }),
        notificacionDePrueba({ id: '1', mensaje: 'Primera.' }),
        notificacionDePrueba({ id: '2', mensaje: 'Segunda.' }),
      ]);
      fixture.detectChanges();

      expect(raiz().querySelectorAll('li')).toHaveLength(3);
      expect(marcadas()).toEqual(['Tercera.']);
    });

    it('una actualización sin novedades no anima nada', () => {
      peticion().flush([notificacionDePrueba({ id: '1', mensaje: 'Primera.' })]);
      fixture.detectChanges();

      boton().click();
      fixture.detectChanges();
      peticion().flush([notificacionDePrueba({ id: '1', mensaje: 'Primera.' })]);
      fixture.detectChanges();

      expect(marcadas()).toEqual([]);
    });

    it('una actualización fallida no consume las novedades: la siguiente sí marca lo que llegó', () => {
      peticion().flush([notificacionDePrueba({ id: '1', mensaje: 'Primera.' })]);
      fixture.detectChanges();

      boton().click();
      fixture.detectChanges();
      peticion().flush('x', { status: 503, statusText: 'x' });
      fixture.detectChanges();

      boton().click();
      fixture.detectChanges();
      peticion().flush([
        notificacionDePrueba({ id: '2', mensaje: 'Nueva.' }),
        notificacionDePrueba({ id: '1', mensaje: 'Primera.' }),
      ]);
      fixture.detectChanges();

      expect(marcadas()).toEqual(['Nueva.']);
    });
  });

  it('un error muestra la alerta y "Actualizar" permite reintentar', () => {
    peticion().flush('x', { status: 503, statusText: 'x' });
    fixture.detectChanges();
    expect(raiz().querySelector('z-alert')?.textContent).toContain(
      'No fue posible conectar con el servidor. Intente de nuevo.',
    );

    boton().click();
    fixture.detectChanges();
    peticion().flush([notificacionDePrueba()]);
    fixture.detectChanges();
    expect(raiz().querySelector('z-alert')).toBeNull();
    expect(raiz().querySelectorAll('li')).toHaveLength(1);
  });
});
