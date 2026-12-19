import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { creditoDePrueba } from '@/testing/pruebas';

import { CreditosPage } from './creditos-page';

describe('CreditosPage', () => {
  let fixture: ComponentFixture<CreditosPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const peticion = () => backend.expectOne('/api/creditos');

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
    fixture = TestBed.createComponent(CreditosPage);
    fixture.detectChanges();
  });
  afterEach(() => backend.verify());

  it('muestra esqueletos en una región status mientras carga', () => {
    expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
    expect(raiz().querySelector('[role=status]')?.textContent).toContain('Cargando sus créditos');
    peticion().flush([]);
  });

  it('dibuja una tarjeta por crédito con monto, saldo, cuota, próxima cuota y "Ver detalle"', () => {
    peticion().flush([
      creditoDePrueba({ id: 'uno' }),
      creditoDePrueba({
        id: 'dos',
        monto: 5_000_000,
        saldoPendiente: 2_000_000,
        cuotaMensual: 468_248.34,
        plazoMeses: 12,
        cuotasPagadas: 7,
        proximaCuota: { numero: 8, fechaVencimiento: '2027-05-01', valor: 468_248.34 },
      }),
    ]);
    fixture.detectChanges();

    expect(raiz().querySelectorAll('z-skeleton')).toHaveLength(0);
    const tarjetas = raiz().querySelectorAll('article');
    expect(tarjetas).toHaveLength(2);

    const primera = tarjetas[0].textContent ?? '';
    expect(primera).toContain('$10.000.000,00');
    expect(primera).toContain('$8.500.000,00'); // saldo pendiente
    expect(primera).toContain('$519.348,94'); // cuota mensual
    expect(primera).toContain('Vigente');
    expect(primera).toContain('Desembolsado el 18 dic 2026');
    expect(primera).toContain('Próxima cuota: 4');
    expect(primera).toContain('Vence el 18 abr 2027');

    // Fecha sin hora: el 1 de mayo no se corre al 30 de abril por la zona horaria.
    expect(tarjetas[1].textContent).toContain('Vence el 1 may 2027');

    const enlace = tarjetas[0].querySelector('a')!;
    expect(enlace.textContent).toContain('Ver detalle');
    expect(enlace.getAttribute('href')).toBe('/creditos/uno');
    expect(tarjetas[1].querySelector('a')?.getAttribute('href')).toBe('/creditos/dos');
  });

  it('las cuotas pagadas se ven como barra de progreso con texto accesible', () => {
    peticion().flush([creditoDePrueba({ cuotasPagadas: 3, plazoMeses: 24 })]);
    fixture.detectChanges();

    const barra = raiz().querySelector('z-progress')!;
    expect(barra.getAttribute('role')).toBe('progressbar');
    expect(barra.getAttribute('aria-label')).toBe('3 de 24 cuotas pagadas');
    expect(barra.getAttribute('aria-valuetext')).toBe('3 de 24 cuotas pagadas');
    expect(barra.getAttribute('aria-valuenow')).toBe('13');
    expect(raiz().querySelector('[data-testid=avance]')?.textContent).toContain(
      '3 de 24 cuotas pagadas',
    );
  });

  it('un crédito pagado muestra su estado y ninguna próxima cuota', () => {
    peticion().flush([
      creditoDePrueba({
        estado: 'PAGADO',
        cuotasPagadas: 24,
        saldoPendiente: 0,
        proximaCuota: null,
      }),
    ]);
    fixture.detectChanges();

    const tarjeta = raiz().querySelector('article')!.textContent ?? '';
    expect(tarjeta).toContain('Pagado');
    expect(tarjeta).toContain('Crédito pagado');
    expect(tarjeta).toContain('24 de 24 cuotas pagadas');
    expect(tarjeta).not.toContain('Próxima cuota');
  });

  it('sin créditos muestra el estado vacío con un enlace a Mis solicitudes', () => {
    peticion().flush([]);
    fixture.detectChanges();

    const vacio = raiz().querySelector('z-empty')!;
    expect(vacio.textContent).toContain('Aún no tiene créditos');
    expect(vacio.textContent).toContain(
      'Cuando un analista apruebe una solicitud, su crédito aparecerá aquí.',
    );
    expect(vacio.querySelector('a')?.getAttribute('href')).toBe('/solicitudes');
    expect(raiz().querySelector('article')).toBeNull();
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
    peticion().flush([creditoDePrueba()]);
    fixture.detectChanges();

    expect(raiz().querySelector('z-alert')).toBeNull();
    expect(raiz().querySelectorAll('article')).toHaveLength(1);
  });
});
