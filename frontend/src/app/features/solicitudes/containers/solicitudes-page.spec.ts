import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { solicitudDePrueba } from '@/testing/pruebas';

import { SolicitudesPage } from './solicitudes-page';

describe('SolicitudesPage', () => {
  let fixture: ComponentFixture<SolicitudesPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const texto = (selector = ':scope') => raiz().querySelector(selector)?.textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn() } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SolicitudesPage);
    fixture.detectChanges();
  });
  afterEach(() => backend.verify());

  const peticion = () => backend.expectOne('/api/solicitudes/mias');

  it('muestra esqueletos mientras carga y el botón "Nueva solicitud"', () => {
    expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
    const nueva = [...raiz().querySelectorAll('a')].find((a) =>
      a.textContent?.includes('Nueva solicitud'),
    );
    expect(nueva?.getAttribute('href')).toBe('/solicitudes/nueva');
    peticion().flush([]);
  });

  it('el estado de carga es una región status con texto para lectores de pantalla', () => {
    const carga = raiz().querySelector('[role=status]');
    expect(carga?.textContent).toContain('Cargando sus solicitudes');
    expect(carga?.querySelector('.sr-only')).not.toBeNull();
    peticion().flush([]);
  });

  it('dibuja una fila por solicitud con monto, plazo, cuota, fecha y badge de estado', () => {
    peticion().flush([
      solicitudDePrueba({ id: 'a', estado: 'PENDIENTE' }),
      solicitudDePrueba({
        id: 'b',
        estado: 'APROBADA',
        monto: 5_000_000,
        plazoMeses: 12,
        cuotaMensual: 468_248.34,
      }),
      solicitudDePrueba({ id: 'c', estado: 'RECHAZADA', motivoRechazo: 'Ingresos insuficientes.' }),
    ]);
    fixture.detectChanges();

    expect(raiz().querySelectorAll('z-skeleton')).toHaveLength(0);
    const filas = raiz().querySelectorAll('table tbody tr');
    expect(filas).toHaveLength(3);

    const [pendiente, aprobada, rechazada] = [...filas].map((f) => f.textContent ?? '');
    expect(pendiente).toContain('18 dic 2026');
    expect(pendiente).toContain('$10.000.000,00');
    expect(pendiente).toContain('24 meses');
    expect(pendiente).toContain('$519.348,94');
    expect(pendiente).toContain('En revisión');
    expect(aprobada).toContain('$5.000.000,00');
    expect(aprobada).toContain('12 meses');
    expect(aprobada).toContain('Aprobada');
    expect(rechazada).toContain('Rechazada');
    expect(rechazada).toContain('Motivo: Ingresos insuficientes.');
  });

  it('las aprobadas enlazan a "Mis créditos" y las demás no', () => {
    peticion().flush([
      solicitudDePrueba({ id: 'a', estado: 'APROBADA' }),
      solicitudDePrueba({ id: 'b', estado: 'PENDIENTE' }),
    ]);
    fixture.detectChanges();

    const enlaces = [...raiz().querySelectorAll('table tbody a')];
    expect(enlaces).toHaveLength(1);
    expect(enlaces[0].textContent).toContain('Ver mis créditos');
    expect(enlaces[0].getAttribute('href')).toBe('/creditos');
  });

  it('repite los datos en tarjetas para pantallas angostas', () => {
    peticion().flush([
      solicitudDePrueba({ estado: 'RECHAZADA', motivoRechazo: 'Ingresos insuficientes.' }),
    ]);
    fixture.detectChanges();

    const tarjetas = raiz().querySelectorAll('ul > li');
    expect(tarjetas).toHaveLength(1);
    expect(tarjetas[0].textContent).toContain('$10.000.000,00');
    expect(tarjetas[0].textContent).toContain('Rechazada');
    expect(tarjetas[0].textContent).toContain('Motivo: Ingresos insuficientes.');
  });

  it('las tarjetas de solicitudes en revisión también dicen que un analista las revisará', () => {
    peticion().flush([solicitudDePrueba({ estado: 'PENDIENTE' })]);
    fixture.detectChanges();

    const tarjeta = raiz().querySelector('ul > li');
    expect(tarjeta?.textContent).toContain('Un analista la revisará pronto.');
  });

  it('sin solicitudes muestra el estado vacío con un enlace al simulador', () => {
    peticion().flush([]);
    fixture.detectChanges();

    expect(texto('z-empty')).toContain('Aún no tiene solicitudes');
    expect(texto('z-empty')).toContain('Simule un crédito para empezar.');
    const enlace = raiz().querySelector('z-empty a');
    expect(enlace?.getAttribute('href')).toBe('/');
    expect(raiz().querySelector('table')).toBeNull();
  });

  it('ante un error muestra la alerta y "Reintentar" vuelve a pedir la lista', () => {
    peticion().flush(
      { codigo: 'NO_DISPONIBLE', mensaje: 'Servicio no disponible.' },
      { status: 503, statusText: 'x' },
    );
    fixture.detectChanges();

    const alerta = raiz().querySelector('z-alert');
    expect(alerta?.textContent).toContain(
      'No fue posible conectar con el servidor. Intente de nuevo.',
    );
    expect(alerta?.getAttribute('role')).toBe('alert');
    expect(raiz().querySelector('z-empty')).toBeNull();

    const reintentar = [...raiz().querySelectorAll('button')].find((b) =>
      b.textContent?.includes('Reintentar'),
    )!;
    reintentar.click();
    fixture.detectChanges();
    peticion().flush([solicitudDePrueba()]);
    fixture.detectChanges();

    expect(raiz().querySelector('z-alert')).toBeNull();
    expect(raiz().querySelectorAll('table tbody tr')).toHaveLength(1);
  });
});
