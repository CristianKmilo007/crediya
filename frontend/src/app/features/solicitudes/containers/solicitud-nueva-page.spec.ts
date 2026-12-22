import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { Simulacion } from '@/features/simulador/models/simulacion.model';
import { ZardSonnerService } from '@/shared/components/sonner';
import { solicitudDePrueba } from '@/testing/pruebas';

import { AVISO_CAPACIDAD_DE_PAGO } from '../components/estimacion-cuota';
import { MENSAJE_SOLICITUD_ENVIADA, SolicitudNuevaPage } from './solicitud-nueva-page';

/** Simulación realista de 10.000.000 a 24 meses (cuota 519.348,94, calculada con la fórmula del dominio). */
const SIMULACION: Simulacion = {
  monto: 10_000_000,
  plazoMeses: 24,
  tasaEfectivaAnual: 24.5,
  tasaMensual: 1.8429,
  cuotaMensual: 519_348.94,
  totalAPagar: 12_464_374.56,
};

describe('SolicitudNuevaPage', () => {
  const sonner = { error: vi.fn(), success: vi.fn() };
  let fixture: ComponentFixture<SolicitudNuevaPage>;
  let backend: HttpTestingController;
  let router: Router;
  let navegar: ReturnType<typeof vi.spyOn>;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const texto = () => raiz().textContent ?? '';
  const campo = (id: string) => raiz().querySelector<HTMLInputElement>(`#${id}`)!;
  const simulaciones = () => backend.match((r) => r.url === '/api/simulaciones');

  /** Avanza el reloj simulado y deja que Angular pinte los cambios. */
  function avanzar(ms: number): void {
    vi.advanceTimersByTime(ms);
    fixture.detectChanges();
  }

  function escribir(id: string, valor: string): void {
    campo(id).value = valor;
    campo(id).dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function enviar(): void {
    raiz().querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  /** Crea la página como si el router la hubiera abierto con `?monto=&plazo=`. */
  function abrir(monto?: string, plazo?: string): void {
    fixture = TestBed.createComponent(SolicitudNuevaPage);
    if (monto !== undefined) {
      fixture.componentRef.setInput('monto', monto);
    }
    if (plazo !== undefined) {
      fixture.componentRef.setInput('plazo', plazo);
    }
    fixture.detectChanges();
  }

  /** Abre con valores válidos, resuelve la simulación y escribe los ingresos. */
  function abrirConCuota(ingresos: string): void {
    abrir('10000000', '24');
    avanzar(1);
    simulaciones()[0].flush(SIMULACION);
    fixture.detectChanges();
    escribir('solicitud-ingresos', ingresos);
  }

  beforeEach(() => {
    vi.useFakeTimers();
    sonner.success.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    navegar = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
  });

  describe('prellenado', () => {
    it('toma monto y plazo de la query string y calcula la cuota con esos valores', () => {
      abrir('5000000', '12');
      expect(campo('solicitud-monto').value).toBe('5.000.000');
      expect(campo('solicitud-plazo').value).toBe('12');
      expect(campo('solicitud-ingresos').value).toBe('');

      avanzar(1);
      const [peticion] = simulaciones();
      expect(peticion.request.params.get('monto')).toBe('5000000');
      expect(peticion.request.params.get('plazo')).toBe('12');
      peticion.flush({ ...SIMULACION, monto: 5_000_000, plazoMeses: 12, cuotaMensual: 468_248.34 });
      fixture.detectChanges();
      expect(texto()).toContain('$468.248,34');
      // Sin ingresos todavía no hay proporción que mostrar.
      expect(raiz().querySelector('[data-testid=proporcion]')).toBeNull();
    });

    it('ignora los valores inválidos o fuera de rango y no consulta nada', () => {
      abrir('abc', '99');
      expect(campo('solicitud-monto').value).toBe('');
      expect(campo('solicitud-plazo').value).toBe('');
      avanzar(1000);
      expect(simulaciones()).toHaveLength(0);
      expect(texto()).toContain('Ingrese el monto y el plazo para ver su cuota estimada.');
    });

    it('cada parámetro se valida por separado', () => {
      abrir('999', '36');
      expect(campo('solicitud-monto').value).toBe('');
      expect(campo('solicitud-plazo').value).toBe('36');
    });
  });

  describe('validación', () => {
    it('no envía y muestra los mensajes si los campos están vacíos', () => {
      abrir();
      enviar();
      expect(texto()).toContain('Ingrese el monto que necesita.');
      expect(texto()).toContain('Ingrese el plazo en meses.');
      expect(texto()).toContain('Ingrese sus ingresos mensuales.');
      backend.expectNone('/api/solicitudes');
    });

    it('aplica los rangos del backend con sus mensajes', () => {
      abrir();
      escribir('solicitud-monto', '500000');
      escribir('solicitud-plazo', '5');
      escribir('solicitud-ingresos', '0');
      expect(texto()).toContain('El monto debe estar entre $1.000.000,00 y $50.000.000,00.');
      expect(texto()).toContain('El plazo debe estar entre 6 y 60 meses.');
      expect(texto()).toContain('Los ingresos mensuales deben ser mayores que cero.');

      escribir('solicitud-monto', '50000001');
      escribir('solicitud-plazo', '61');
      expect(texto()).toContain('El monto debe estar entre');
      expect(texto()).toContain('El plazo debe estar entre 6 y 60 meses.');
    });

    it('deja solo números en los tres campos y los envía sin los puntos de miles', () => {
      abrir();
      escribir('solicitud-monto', '$1.500.000,00');
      escribir('solicitud-plazo', '12e');
      escribir('solicitud-ingresos', '-3000000');
      expect(campo('solicitud-monto').value).toBe('1.500.000');
      expect(campo('solicitud-plazo').value).toBe('12');
      expect(campo('solicitud-ingresos').value).toBe('3.000.000');

      enviar();
      expect(backend.expectOne('/api/solicitudes').request.body).toEqual({
        monto: 1_500_000,
        plazoMeses: 12,
        ingresosMensuales: 3_000_000,
      });
    });

    it('marca el campo inválido para los lectores de pantalla', () => {
      abrir();
      escribir('solicitud-monto', '1');
      expect(campo('solicitud-monto').getAttribute('aria-invalid')).toBe('true');
      expect(campo('solicitud-monto').getAttribute('aria-describedby')).toBe(
        'solicitud-monto-error',
      );
    });
  });

  describe('cuota estimada', () => {
    it('muestra qué parte de los ingresos ocupa la cuota, sin advertencia por debajo del 30 %', () => {
      abrirConCuota('3000000');
      expect(raiz().querySelector('[data-testid=proporcion]')?.textContent).toContain('17,3 %');
      expect(texto()).not.toContain(AVISO_CAPACIDAD_DE_PAGO);
    });

    it('advierte, sin bloquear el envío, cuando la cuota supera el 30 % de los ingresos', () => {
      abrirConCuota('1500000');
      expect(raiz().querySelector('[data-testid=proporcion]')?.textContent).toContain('34,6 %');
      expect(texto()).toContain(
        'Con esta cuota, la solicitud podría ser rechazada: supera el 30 % de sus ingresos mensuales.',
      );

      enviar();
      expect(backend.expectOne('/api/solicitudes').request.body.ingresosMensuales).toBe(1_500_000);
    });

    it('la advertencia se anuncia una sola vez: la alerta la lleva y la región polite solo anuncia la cuota', () => {
      abrirConCuota('1500000');
      const apariciones = (texto().match(/supera el 30 % de sus ingresos mensuales/g) ?? []).length;
      expect(apariciones).toBe(1);
      expect(raiz().querySelector('[aria-live=polite]')?.textContent).toBe(
        'Cuota estimada de $519.348,94 durante 24 meses.',
      );
    });

    it('la advertencia desaparece al subir los ingresos', () => {
      abrirConCuota('1500000');
      escribir('solicitud-ingresos', '2000000');
      expect(texto()).not.toContain(AVISO_CAPACIDAD_DE_PAGO);
    });

    it('espera 500 ms de calma y cancela la consulta anterior al cambiar el plazo', () => {
      abrir('10000000', '24');
      avanzar(1);
      const primera = simulaciones()[0];

      escribir('solicitud-plazo', '36');
      avanzar(300);
      expect(primera.cancelled).toBe(true);
      expect(simulaciones()).toHaveLength(0);
      avanzar(250);
      const [nueva] = simulaciones();
      expect(nueva.request.params.get('plazo')).toBe('36');
      nueva.flush({ ...SIMULACION, plazoMeses: 36 });
    });

    it('si el plazo deja de ser válido no consulta y limpia el resultado', () => {
      abrir('10000000', '24');
      avanzar(1);
      simulaciones()[0].flush(SIMULACION);
      fixture.detectChanges();

      escribir('solicitud-plazo', '3');
      avanzar(1000);
      expect(simulaciones()).toHaveLength(0);
      expect(texto()).toContain('Ingrese el monto y el plazo para ver su cuota estimada.');
    });

    it('ante un 429 muestra la espera de Retry-After y no hace más consultas hasta que termine', () => {
      abrir('10000000', '24');
      avanzar(1);
      simulaciones()[0].flush(
        { codigo: 'LIMITE_EXCEDIDO', mensaje: 'Demasiadas simulaciones.' },
        { status: 429, statusText: 'x', headers: { 'Retry-After': '2' } },
      );
      fixture.detectChanges();
      expect(texto()).toContain('Podrá simular de nuevo en 2 segundos');

      escribir('solicitud-plazo', '30');
      avanzar(600);
      expect(simulaciones()).toHaveLength(0);

      avanzar(1500);
      avanzar(1);
      const [reintento] = simulaciones();
      expect(reintento.request.params.get('plazo')).toBe('30');
      reintento.flush({ ...SIMULACION, plazoMeses: 30 });
    });

    it('un error al calcular la cuota no impide enviar y ofrece reintentar', () => {
      abrir('10000000', '24');
      avanzar(1);
      simulaciones()[0].flush('x', { status: 502, statusText: 'x' });
      fixture.detectChanges();
      expect(raiz().querySelector('app-estimacion-cuota z-alert')?.textContent).toContain(
        'No fue posible conectar con el servidor.',
      );

      const reintentar = [...raiz().querySelectorAll('app-estimacion-cuota button')].find((b) =>
        b.textContent?.includes('Intentar de nuevo'),
      ) as HTMLButtonElement;
      reintentar.click();
      avanzar(1);
      simulaciones()[0].flush(SIMULACION);
      fixture.detectChanges();
      expect(texto()).toContain('$519.348,94');
    });
  });

  describe('envío', () => {
    function llenarYEnviar(): void {
      abrirConCuota('3000000');
      enviar();
    }

    it('envía POST /api/solicitudes con los tres valores y muestra el estado ocupado', () => {
      llenarYEnviar();
      const peticion = backend.expectOne('/api/solicitudes');
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toEqual({
        monto: 10_000_000,
        plazoMeses: 24,
        ingresosMensuales: 3_000_000,
      });

      const boton = raiz().querySelector('button[type=submit]')!;
      expect(boton.getAttribute('aria-busy')).toBe('true');
      expect(boton.textContent).toContain('Enviando…');

      enviar(); // un segundo envío con el primero en curso no hace nada
      peticion.flush(solicitudDePrueba(), { status: 201, statusText: 'Created' });
    });

    it('al terminar avisa con un toast y vuelve a /solicitudes', () => {
      llenarYEnviar();
      backend.expectOne('/api/solicitudes').flush(solicitudDePrueba(), {
        status: 201,
        statusText: 'Created',
      });

      expect(sonner.success).toHaveBeenCalledWith(
        'Solicitud enviada. Le avisaremos cuando un analista la revise.',
      );
      expect(MENSAJE_SOLICITUD_ENVIADA).toBe(
        'Solicitud enviada. Le avisaremos cuando un analista la revise.',
      );
      expect(navegar).toHaveBeenCalledWith('/solicitudes');
    });

    it('muestra los detalles de un 400 junto a su campo y los quita al editarlo', () => {
      llenarYEnviar();
      backend.expectOne('/api/solicitudes').flush(
        {
          codigo: 'DATOS_INVALIDOS',
          mensaje: 'Los datos enviados no son válidos',
          detalles: [
            'monto: debe ser mayor que cero',
            'ingresosMensuales: fuera del rango permitido',
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      fixture.detectChanges();

      expect(raiz().querySelector('#solicitud-monto-error')?.textContent).toContain(
        'debe ser mayor que cero',
      );
      expect(raiz().querySelector('#solicitud-ingresos-error')?.textContent).toContain(
        'fuera del rango permitido',
      );
      // Todos los detalles tenían campo: no hace falta la alerta general.
      expect(raiz().querySelector('form > z-alert')).toBeNull();
      expect(raiz().querySelector('button[type=submit]')?.getAttribute('aria-busy')).toBe('false');

      escribir('solicitud-monto', '9000000');
      expect(raiz().querySelector('#solicitud-monto-error')).toBeNull();
    });

    it('un 422 de negocio se muestra en la alerta superior y permite volver a intentar', () => {
      llenarYEnviar();
      backend.expectOne('/api/solicitudes').flush(
        {
          codigo: 'MONTO_FUERA_DE_RANGO',
          mensaje: 'El monto debe estar entre 1000000 y 50000000 COP',
        },
        { status: 422, statusText: 'Unprocessable Content' },
      );
      fixture.detectChanges();

      const alerta = raiz().querySelector('form > z-alert');
      expect(alerta?.textContent).toContain('No fue posible enviar la solicitud');
      expect(alerta?.textContent).toContain('El monto debe estar entre 1000000 y 50000000 COP');
      expect(navegar).not.toHaveBeenCalled();

      enviar();
      backend
        .expectOne('/api/solicitudes')
        .flush(solicitudDePrueba(), { status: 201, statusText: 'x' });
    });

    it('un error de conexión se muestra en la alerta con el mensaje de red', () => {
      llenarYEnviar();
      backend.expectOne('/api/solicitudes').error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();
      expect(raiz().querySelector('form > z-alert')?.textContent).toContain(
        'No fue posible conectar con el servidor. Intente de nuevo.',
      );
    });
  });
});
