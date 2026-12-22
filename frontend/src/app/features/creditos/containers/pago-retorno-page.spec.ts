import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';

import { PagoEnLinea } from '../models/credito.model';
import { ESPERA_REINTENTO_MS, PagoRetornoPage, REINTENTOS_AUTOMATICOS } from './pago-retorno-page';

const INTENTO = '9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f';
const CREDITO = '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01';
const URL_CONFIRMACION = `/api/creditos/pagos/intentos/${INTENTO}/confirmacion`;
const URL_OPENPAY = 'https://sandbox-dashboard.openpay.co/paynet-pdf/abc';

describe('PagoRetornoPage', () => {
  let fixture: ComponentFixture<PagoRetornoPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const plano = (el: Element | null) => (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const texto = () => plano(raiz());
  const region = () => raiz().querySelector<HTMLElement>('[data-testid=resultado-pago]')!;
  const titulo = () => plano(raiz().querySelector('h1'));
  /** La fila "Cuota N — valor" de las vistas que no son el pago aprobado. */
  const cuota = () =>
    [...raiz().querySelectorAll('[data-testid=cuota-pago] > *')].map(plano).join(' ');
  const sello = () => raiz().querySelector('.sello-pagada');
  const boton = (nombre: string) =>
    [...raiz().querySelectorAll<HTMLElement>('button, a')].find((e) =>
      e.textContent?.includes(nombre),
    ) as HTMLButtonElement | HTMLAnchorElement | undefined;

  const intento = (parcial: Partial<PagoEnLinea> = {}): PagoEnLinea => ({
    intentoId: INTENTO,
    creditoId: CREDITO,
    numeroCuota: 3,
    valor: 936_496.68,
    estado: 'PENDIENTE',
    urlPago: URL_OPENPAY,
    motivo: null,
    ...parcial,
  });

  const error = (codigo: string, mensaje: string, status: number) => ({
    cuerpo: { codigo, mensaje },
    opciones: { status, statusText: 'x' },
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn(), success: vi.fn(), info: vi.fn() } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    backend.verify();
  });

  /** Abre la página con el `intentoId` de la ruta; deja la confirmación pendiente. */
  function abrir(): void {
    fixture = TestBed.createComponent(PagoRetornoPage);
    fixture.componentRef.setInput('intentoId', INTENTO);
    fixture.detectChanges();
  }

  /** Responde la confirmación pendiente y redibuja. */
  function responder(pago: PagoEnLinea): void {
    backend.expectOne(URL_CONFIRMACION).flush(pago);
    fixture.detectChanges();
  }

  function responderError(codigo: string, mensaje: string, status: number): void {
    const { cuerpo, opciones } = error(codigo, mensaje, status);
    backend.expectOne(URL_CONFIRMACION).flush(cuerpo, opciones);
    fixture.detectChanges();
  }

  /** Deja pasar la espera entre consultas automáticas. */
  function esperarReintento(): void {
    vi.advanceTimersByTime(ESPERA_REINTENTO_MS);
    fixture.detectChanges();
  }

  it('al abrir pide la confirmación una vez, sin cuerpo, y muestra "confirmando" ocupado', () => {
    abrir();

    const peticion = backend.expectOne(URL_CONFIRMACION);
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toBeNull();
    expect(titulo()).toBe('Confirmando su pago…');
    expect(region().getAttribute('aria-busy')).toBe('true');
    peticion.flush(intento({ estado: 'APROBADO', urlPago: null }));
  });

  it('el resultado vive en una región aria-live y deja de estar ocupada al responder', () => {
    abrir();
    responder(intento({ estado: 'APROBADO', urlPago: null }));

    expect(region().getAttribute('aria-live')).toBe('polite');
    expect(region().getAttribute('aria-busy')).toBe('false');
    expect(titulo()).toBe('Su pago fue aprobado');
  });

  it('el resultado es el único título de la página y está dentro de la región que se anuncia', () => {
    abrir();
    responder(intento({ estado: 'APROBADO', urlPago: null }));

    const titulos = raiz().querySelectorAll('h1');
    expect(titulos).toHaveLength(1);
    expect(region().contains(titulos[0])).toBe(true);
  });

  it('ignora los parámetros de consulta: solo envía el intentoId de la ruta', () => {
    // La página no lee la dirección: aunque Openpay agregue `?id=...`, la petición no cambia.
    abrir();
    const peticion = backend.expectOne(URL_CONFIRMACION);
    expect(peticion.request.urlWithParams).toBe(URL_CONFIRMACION);
    expect(peticion.request.params.keys()).toEqual([]);
    peticion.flush(intento({ estado: 'APROBADO', urlPago: null }));
  });

  describe('APROBADO', () => {
    it('muestra el valor, la cuota y el sello "Pagada", y lleva al crédito', () => {
      abrir();
      responder(intento({ estado: 'APROBADO', urlPago: null }));

      expect(texto()).toContain('$936.496,68');
      expect(texto()).toContain('Cuota 3');
      expect(plano(sello())).toBe('Pagada');
      expect(raiz().querySelector('z-alert')).toBeNull();
      const ver = boton('Ver el crédito') as HTMLAnchorElement;
      expect(ver.getAttribute('href')).toBe(`/creditos/${CREDITO}`);
      backend.expectNone(URL_CONFIRMACION);
    });

    it('muestra el motivo como un aviso cuando viene', () => {
      const motivo = 'La cuota ya estaba pagada cuando Openpay aprobó el cobro; el cobro requiere un reembolso manual.';
      abrir();
      responder(intento({ estado: 'APROBADO', urlPago: null, motivo }));

      const aviso = raiz().querySelector('z-alert');
      expect(plano(aviso)).toContain(motivo);
      // Ya está dentro de una región "polite": con role="alert" un lector de pantalla lo interrumpiría y lo repetiría.
      expect(aviso?.getAttribute('role')).toBe('status');
    });

    it.each([
      ['pendiente con la página de pago abierta', { estado: 'PENDIENTE' }],
      ['pendiente con un pago en curso', { estado: 'PENDIENTE', urlPago: null }],
      ['rechazado', { estado: 'RECHAZADO', urlPago: null }],
      ['fallido', { estado: 'FALLIDO', urlPago: null }],
      ['con un estado desconocido', { estado: 'OTRO', urlPago: null }],
    ])('el sello es exclusivo del pago aprobado: un pago %s no lo lleva', (_, parcial) => {
      vi.useFakeTimers();
      abrir();
      responder(intento(parcial));

      expect(sello()).toBeNull();
      expect(cuota()).toBe('Cuota 3 $936.496,68');
    });
  });

  describe('PENDIENTE', () => {
    beforeEach(() => vi.useFakeTimers());

    it('avisa que el pago todavía no se completó y consulta sola, sin mostrar "Verificar de nuevo" todavía', () => {
      abrir();
      responder(intento());

      expect(titulo()).toBe('Su pago todavía no se completó');
      expect(texto()).toContain('Volveremos a consultar en unos segundos. No cierre esta página.');
      expect(texto()).not.toContain('La página de pago sigue abierta'); // el enlace para volver aún no se ofrece
      expect(boton('Verificar de nuevo')).toBeUndefined();
      backend.expectNone(URL_CONFIRMACION); // aún no pasaron los 3 s
    });

    it('reintenta 3 veces, 3 s aparte, y después ofrece verificar y volver a la página de pago', () => {
      abrir();
      responder(intento());

      for (let i = 1; i <= REINTENTOS_AUTOMATICOS; i++) {
        vi.advanceTimersByTime(ESPERA_REINTENTO_MS - 1);
        backend.expectNone(URL_CONFIRMACION);
        esperarReintento();
        responder(intento());
      }
      // Después de la inicial y 3 reintentos no se programa ninguno más.
      vi.advanceTimersByTime(ESPERA_REINTENTO_MS * 5);
      backend.expectNone(URL_CONFIRMACION);

      expect(boton('Verificar de nuevo')).toBeDefined();
      expect(texto()).not.toContain('Volveremos a consultar');
      expect(texto()).toContain(
        'La página de pago sigue abierta: puede volver a ella para completar el pago.',
      );
      const volver = boton('Volver a la página de pago') as HTMLAnchorElement;
      expect(volver.getAttribute('href')).toBe(URL_OPENPAY);
    });

    it('con la página abierta y un motivo de Openpay, lo muestra y ofrece volver a la página de pago', () => {
      const motivo = 'La tarjeta fue rechazada por el banco.';
      abrir();
      responder(intento({ motivo }));
      for (let i = 0; i < REINTENTOS_AUTOMATICOS; i++) {
        esperarReintento();
        responder(intento({ motivo }));
      }

      expect(texto()).toContain('Su pago todavía no se completó');
      expect(plano(raiz().querySelector('[data-testid=motivo-pago]'))).toBe(motivo);
      expect(boton('Volver a la página de pago')).toBeDefined();
    });

    it('con un pago en curso (sin urlPago) muestra el motivo y nunca ofrece volver a la página de pago', () => {
      const motivo = 'Tiene un pago en curso. Espere unos minutos a que se confirme y vuelva a consultar.';
      abrir();
      responder(intento({ urlPago: null, motivo }));

      expect(texto()).toContain('Su pago está en curso');
      expect(texto()).not.toContain('Su pago todavía no se completó');
      expect(plano(raiz().querySelector('[data-testid=motivo-pago]'))).toBe(motivo);
      for (let i = 0; i < REINTENTOS_AUTOMATICOS; i++) {
        esperarReintento();
        responder(intento({ urlPago: null, motivo }));
      }
      expect(boton('Verificar de nuevo')).toBeDefined();
      expect(boton('Volver a la página de pago')).toBeUndefined();
    });

    it('si un reintento ya trae el resultado, deja de consultar', () => {
      abrir();
      responder(intento());
      esperarReintento();
      responder(intento({ estado: 'APROBADO', urlPago: null }));

      expect(texto()).toContain('Su pago fue aprobado');
      vi.advanceTimersByTime(ESPERA_REINTENTO_MS * 5);
      backend.expectNone(URL_CONFIRMACION);
    });

    it('"Verificar de nuevo" vuelve a consultar y reinicia el conteo automático', () => {
      abrir();
      responder(intento());
      for (let i = 0; i < REINTENTOS_AUTOMATICOS; i++) {
        esperarReintento();
        responder(intento());
      }

      (boton('Verificar de nuevo') as HTMLButtonElement).click();
      fixture.detectChanges();
      responder(intento()); // otra consulta manual, otra vez pendiente
      expect(boton('Verificar de nuevo')).toBeUndefined(); // vuelve a esperar los reintentos solos

      esperarReintento();
      responder(intento({ estado: 'RECHAZADO', urlPago: null, motivo: 'Fondos insuficientes.' }));
      expect(titulo()).toBe('El pago no fue aprobado');
    });

    it('no ofrece volver a la página si la dirección no es https, ni dice que se puede', () => {
      abrir();
      responder(intento({ urlPago: 'http://sandbox-dashboard.openpay.co/pago' }));
      for (let i = 0; i < REINTENTOS_AUTOMATICOS; i++) {
        esperarReintento();
        responder(intento({ urlPago: 'http://sandbox-dashboard.openpay.co/pago' }));
      }

      expect(boton('Verificar de nuevo')).toBeDefined();
      expect(boton('Volver a la página de pago')).toBeUndefined();
      expect(texto()).not.toContain('La página de pago sigue abierta');
    });

    it('sin urlPago ni motivo (el intento aún se prepara) lo dice y solo ofrece verificar', () => {
      abrir();
      responder(intento({ urlPago: null }));
      for (let i = 0; i < REINTENTOS_AUTOMATICOS; i++) {
        esperarReintento();
        responder(intento({ urlPago: null }));
      }

      expect(texto()).toContain('Aún no tenemos una respuesta definitiva.');
      expect(boton('Verificar de nuevo')).toBeDefined();
      expect(boton('Volver a la página de pago')).toBeUndefined();
    });

    it('si un reintento falla, dice que no hubo conexión, conserva la cuota y no ofrece volver a la página', () => {
      abrir();
      responder(intento());
      esperarReintento();
      backend.expectOne(URL_CONFIRMACION).error(new ProgressEvent('error'));
      fixture.detectChanges();

      expect(titulo()).toBe('No pudimos comunicarnos con el servidor');
      expect(cuota()).toBe('Cuota 3 $936.496,68');
      expect(boton('Verificar de nuevo')).toBeDefined();
      expect(boton('Volver a la página de pago')).toBeUndefined();
    });

    it('al destruir la página se cancela el temporizador y no se consulta más', () => {
      abrir();
      responder(intento());

      fixture.destroy();
      vi.advanceTimersByTime(ESPERA_REINTENTO_MS * 5);
      backend.expectNone(URL_CONFIRMACION);
    });
  });

  describe('RECHAZADO y FALLIDO', () => {
    it('RECHAZADO muestra el motivo y vuelve al crédito', () => {
      abrir();
      responder(
        intento({
          estado: 'RECHAZADO',
          urlPago: null,
          motivo: 'El intento de pago venció sin completarse. Inicie un nuevo pago.',
        }),
      );

      expect(titulo()).toBe('El pago no fue aprobado');
      expect(texto()).toContain('El intento de pago venció sin completarse. Inicie un nuevo pago.');
      expect(boton('Volver al crédito')?.getAttribute('href')).toBe(`/creditos/${CREDITO}`);
      expect(boton('Verificar de nuevo')).toBeUndefined();
    });

    it('RECHAZADO no afirma que la cuota siga pendiente: pudo pagarse después con una tarjeta guardada', () => {
      abrir();
      responder(
        intento({
          estado: 'RECHAZADO',
          urlPago: null,
          motivo: 'La página de pago se cerró porque eligió pagar con una tarjeta guardada.',
        }),
      );

      expect(texto()).toContain('La página de pago se cerró porque eligió pagar con una tarjeta guardada.');
      expect(texto()).toContain('Si la cuota sigue pendiente, puede intentar el pago de nuevo desde el crédito.');
      expect(texto()).not.toContain('Su cuota sigue pendiente');
    });

    it('FALLIDO muestra el motivo y vuelve al crédito', () => {
      abrir();
      responder(intento({ estado: 'FALLIDO', urlPago: null, motivo: 'Openpay rechazó la creación.' }));

      expect(titulo()).toBe('No se pudo completar el pago');
      expect(texto()).toContain('Openpay rechazó la creación.');
      expect(boton('Volver al crédito')?.getAttribute('href')).toBe(`/creditos/${CREDITO}`);
    });

    it('un estado desconocido no se presenta como un pago exitoso', () => {
      abrir();
      responder(intento({ estado: 'OTRO', urlPago: null }));

      expect(texto()).not.toContain('Su pago fue aprobado');
      expect(texto()).toContain('No pudimos confirmar su pago');
    });
  });

  describe('errores', () => {
    it('404 dice que no encontró el intento y lleva a la lista de créditos', () => {
      abrir();
      responderError('CREDITO_NO_ENCONTRADO', 'No existe.', 404);

      expect(titulo()).toBe('No encontramos ese intento de pago');
      expect(cuota()).toBe(''); // no se conoce ningún intento: no hay cuota que mostrar
      expect(boton('Ir a Mis créditos')?.getAttribute('href')).toBe('/creditos');
      expect(boton('Verificar de nuevo')).toBeUndefined();
    });

    it('503 dice que no pudo comunicarse con Openpay y deja verificar de nuevo, sin reintentos solos', () => {
      vi.useFakeTimers();
      abrir();
      responderError('PASARELA_NO_DISPONIBLE', 'Openpay no respondió.', 503);

      expect(titulo()).toBe('No pudimos comunicarnos con Openpay');
      expect(texto()).toContain(
        'Su pago no se perdió. Intente verificar de nuevo en unos segundos.',
      );
      vi.advanceTimersByTime(ESPERA_REINTENTO_MS * 5);
      backend.expectNone(URL_CONFIRMACION);

      (boton('Verificar de nuevo') as HTMLButtonElement).click();
      fixture.detectChanges();
      responder(intento({ estado: 'APROBADO', urlPago: null }));
      expect(texto()).toContain('Su pago fue aprobado');
    });

    it.each([502, 503, 504])(
      'un %s genérico (proxy con el servicio caído) dice que no hubo conexión con el servidor, sin culpar a Openpay',
      (status) => {
        abrir();
        backend.expectOne(URL_CONFIRMACION).flush('<html>', { status, statusText: 'x' });
        fixture.detectChanges();

        expect(titulo()).toBe('No pudimos comunicarnos con el servidor');
        expect(texto()).toContain(
          'Su pago no se perdió. Intente verificar de nuevo en unos minutos.',
        );
        expect(texto()).not.toContain('Openpay');
        expect(boton('Verificar de nuevo')).toBeDefined();
      },
    );

    it('un SIN_CONEXION (sin red) muestra el texto genérico y deja verificar de nuevo', () => {
      abrir();
      backend.expectOne(URL_CONFIRMACION).error(new ProgressEvent('error'));
      fixture.detectChanges();

      expect(titulo()).toBe('No pudimos comunicarnos con el servidor');
      expect(texto()).not.toContain('Openpay');
      expect(boton('Verificar de nuevo')).toBeDefined();
    });

    it('409 PAGO_EN_LINEA_DESHABILITADO muestra el mensaje de la API', () => {
      abrir();
      responderError(
        'PAGO_EN_LINEA_DESHABILITADO',
        'El pago en línea está deshabilitado.',
        409,
      );

      expect(texto()).toContain('El pago en línea está deshabilitado.');
      expect(boton('Verificar de nuevo')).toBeUndefined();
    });

    it('cualquier otro error muestra su mensaje y permite verificar de nuevo', () => {
      abrir();
      responderError('ERROR_INTERNO', 'Falló algo.', 500);

      expect(texto()).toContain('No pudimos confirmar su pago');
      expect(texto()).toContain('Falló algo.');
      (boton('Verificar de nuevo') as HTMLButtonElement).click();
      fixture.detectChanges();
      responder(intento({ estado: 'APROBADO', urlPago: null }));
      expect(texto()).toContain('Su pago fue aprobado');
    });

    it('"Verificar de nuevo" no envía otra consulta mientras una está en vuelo', () => {
      abrir();
      responderError('ERROR_INTERNO', 'Falló algo.', 500);

      const verificar = boton('Verificar de nuevo') as HTMLButtonElement;
      verificar.click();
      fixture.detectChanges();
      expect(boton('Verificar de nuevo')?.hasAttribute('disabled')).toBe(true);
      boton('Verificar de nuevo')!.click();
      fixture.detectChanges();
      backend.expectOne(URL_CONFIRMACION).flush(intento({ estado: 'APROBADO', urlPago: null }));
    });
  });
});
