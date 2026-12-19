import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { SessionStore } from '@/core/auth/session.store';
import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { SimuladorControlesComponent } from '../components/simulador-controles';
import { Simulacion } from '../models/simulacion.model';
import { SimuladorPage } from './simulador-page';

const SIMULACION: Simulacion = {
  monto: 10_000_000,
  plazoMeses: 24,
  tasaEfectivaAnual: 24.5,
  tasaMensual: 1.8429,
  cuotaMensual: 519_348.94,
  totalAPagar: 12_464_374.56,
};

describe('SimuladorPage', () => {
  let fixture: ComponentFixture<SimuladorPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const texto = () => raiz().textContent ?? '';

  /** Avanza el reloj simulado y deja que Angular pinte los cambios. */
  function avanzar(ms: number): void {
    vi.advanceTimersByTime(ms);
    fixture.detectChanges();
  }

  const peticiones = () => backend.match((r) => r.url === '/api/simulaciones');
  const unaPeticion = (): TestRequest => {
    const lista = peticiones();
    expect(lista).toHaveLength(1);
    return lista[0];
  };

  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      imports: [SimuladorPage],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn() } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SimuladorPage);
    fixture.detectChanges();
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
  });

  /** Ajusta los controles como lo haría el usuario, a través de la salida del componente de controles. */
  function controles(): SimuladorControlesComponent {
    return fixture.debugElement.query(By.directive(SimuladorControlesComponent)).componentInstance;
  }

  it('consulta de inmediato con los valores iniciales y pinta el resultado en el cupón', () => {
    avanzar(1);
    const peticion = unaPeticion();
    expect(peticion.request.params.get('monto')).toBe('10000000');
    expect(peticion.request.params.get('plazo')).toBe('24');

    expect(raiz().querySelector('z-skeleton')).not.toBeNull();
    peticion.flush(SIMULACION);
    fixture.detectChanges();

    expect(raiz().querySelector('z-skeleton')).toBeNull();
    expect(texto()).toContain('$519.348,94');
    expect(texto()).toContain('24,50 %');
    expect(texto()).toContain('1,8429 %');
    expect(texto()).toContain('$12.464.374,56');
    expect(texto()).toContain('$2.464.374,56'); // total de intereses
    expect(texto()).toContain(
      'Proyección indicativa. Las cuotas definitivas se calculan al desembolsar el crédito.',
    );
  });

  it('anuncia el resultado en una región polite para lectores de pantalla', () => {
    avanzar(1);
    unaPeticion().flush(SIMULACION);
    fixture.detectChanges();
    const region = raiz().querySelector('[aria-live=polite]');
    expect(region?.textContent).toContain('Cuota mensual de $519.348,94 durante 24 meses');
  });

  it('recalcula tras 500 ms de calma y cancela la consulta anterior', () => {
    avanzar(1);
    const primera = unaPeticion();

    controles().montoCambia.emit(5_000_000);
    fixture.detectChanges();
    avanzar(300);
    controles().plazoCambia.emit(12);
    fixture.detectChanges();
    avanzar(300); // 600 ms desde el primer cambio, pero solo 300 desde el último
    expect(peticiones()).toHaveLength(0);
    expect(primera.cancelled).toBe(true);

    avanzar(250);
    const nueva = unaPeticion();
    expect(nueva.request.params.get('monto')).toBe('5000000');
    expect(nueva.request.params.get('plazo')).toBe('12');
    nueva.flush({
      ...SIMULACION,
      monto: 5_000_000,
      plazoMeses: 12,
      cuotaMensual: 475_000,
      totalAPagar: 5_700_000,
    });
    fixture.detectChanges();
    expect(texto()).toContain('$475.000,00');
  });

  it('ante un 429 muestra la espera de Retry-After, cuenta los segundos y vuelve a consultar al terminar', () => {
    avanzar(1);
    unaPeticion().flush(
      { codigo: 'LIMITE_EXCEDIDO', mensaje: 'Demasiadas simulaciones.' },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '3' } },
    );
    fixture.detectChanges();
    expect(texto()).toContain('Alcanzó el límite de simulaciones');
    expect(texto()).toContain('Podrá simular de nuevo en 3 segundos');

    // Cambios durante la espera no consultan.
    controles().montoCambia.emit(8_000_000);
    avanzar(600);
    expect(peticiones()).toHaveLength(0);

    avanzar(1400); // 2 s desde el 429
    expect(texto()).toContain('Podrá simular de nuevo en 1 segundo.');

    avanzar(1000); // 3 s: termina la espera
    avanzar(1);
    const reintento = unaPeticion();
    expect(reintento.request.params.get('monto')).toBe('8000000');
    reintento.flush({ ...SIMULACION, monto: 8_000_000 });
    fixture.detectChanges();
    expect(texto()).not.toContain('Alcanzó el límite');
    expect(texto()).toContain('$519.348,94');
  });

  it('muestra otros errores de la API con un botón para intentar de nuevo', () => {
    avanzar(1);
    unaPeticion().flush(
      {
        codigo: 'MONTO_FUERA_DE_RANGO',
        mensaje: 'El monto debe estar entre 1.000.000 y 50.000.000.',
      },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    fixture.detectChanges();
    expect(raiz().querySelector('z-alert')?.textContent).toContain('El monto debe estar entre');

    raiz().querySelector<HTMLButtonElement>('button[z-button]')!.click();
    avanzar(1);
    unaPeticion().flush(SIMULACION);
    fixture.detectChanges();
    expect(texto()).toContain('$519.348,94');
  });

  describe('botón "Solicitar este crédito"', () => {
    const enlace = () =>
      [...raiz().querySelectorAll('a')].find((a) =>
        a.textContent?.includes('Solicitar este crédito'),
      );

    function resolverSimulacion(): void {
      avanzar(1);
      unaPeticion().flush(SIMULACION);
      fixture.detectChanges();
    }

    it('sin sesión lleva a /ingresar con el returnUrl de la solicitud', () => {
      resolverSimulacion();
      expect(enlace()?.getAttribute('href')).toBe(
        '/ingresar?returnUrl=%2Fsolicitudes%2Fnueva%3Fmonto%3D10000000%26plazo%3D24',
      );
    });

    it('un cliente va directo a /solicitudes con monto y plazo', () => {
      TestBed.inject(SessionStore).iniciar(respuestaLogin('CLIENTE'));
      resolverSimulacion();
      expect(enlace()?.getAttribute('href')).toBe('/solicitudes/nueva?monto=10000000&plazo=24');
    });

    it('un analista no lo ve', () => {
      TestBed.inject(SessionStore).iniciar(respuestaLogin('ANALISTA'));
      resolverSimulacion();
      expect(enlace()).toBeUndefined();
    });
  });
});
