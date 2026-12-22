import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { NAVEGADOR } from '@/core/navegador';
import { RELOJ } from '@/core/reloj';
import { errorInterceptor } from '@/core/http/error.interceptor';
import { OpenpayService } from '@/features/tarjetas/data-access/openpay.service';
import { Tarjeta } from '@/features/tarjetas/models/tarjeta.model';
import { ZardSonnerService } from '@/shared/components/sonner';
import { creditoDetalleDePrueba, cuotasDePrueba } from '@/testing/pruebas';

import { CreditoDetallePage, MENSAJE_URL_PAGO_INVALIDA } from './credito-detalle-page';

const ID = '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01';
const INTENTO = '9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f';
const URL_PASARELA = '/api/creditos/pagos/pasarela';
const URL_TARJETAS = '/api/creditos/tarjetas';
const URL_PAGO = `/api/creditos/${ID}/cuotas/2/pago-con-tarjeta`;
const CONFIG = { merchantId: 'm-prueba', llavePublica: 'pk_prueba', sandbox: true };

function tarjeta(parcial: Partial<Tarjeta> = {}): Tarjeta {
  return {
    id: 't1',
    marca: 'visa',
    terminacion: '1234',
    titular: 'TITULAR DE PRUEBA',
    mesVencimiento: 4,
    anioVencimiento: 2029,
    banco: null,
    tipo: 'credit',
    ...parcial,
  };
}

const TARJETAS = [
  tarjeta(),
  tarjeta({ id: 't2', marca: 'mastercard', terminacion: '5678', mesVencimiento: 11, anioVencimiento: 2030 }),
];

/** Pago con tarjeta de la cuota 2 ($519.348,94 se cobra como $519.349,00). */
const intento = (parcial: Record<string, unknown> = {}) => ({
  intentoId: INTENTO,
  creditoId: ID,
  numeroCuota: 2,
  valor: 519_348.94,
  estado: 'APROBADO',
  urlPago: null,
  motivo: null,
  ...parcial,
});

describe('CreditoDetallePage: pagar con una tarjeta guardada', () => {
  const sonner = { success: vi.fn(), info: vi.fn(), error: vi.fn() };
  const navegador = { irA: vi.fn() };
  /** OpenpayService falso: nunca se carga Openpay.js ni se llama a Openpay. */
  const openpay = { preparar: vi.fn(), sesionDispositivo: vi.fn(), crearToken: vi.fn() };
  let fixture: ComponentFixture<CreditoDetallePage>;
  let backend: HttpTestingController;
  let irARuta: ReturnType<typeof vi.spyOn>;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const plano = (el: Element | null) => (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const overlay = () => document.querySelector('.cdk-overlay-container') as HTMLElement;
  const panel = () => overlay().querySelector<HTMLElement>('[role=alertdialog]');
  const dialogoAbierto = () => panel()?.getAttribute('data-state') === 'open';
  const boton = (nombre: string) =>
    [...panel()!.querySelectorAll('button')].find((b) =>
      b.textContent?.includes(nombre),
    ) as HTMLButtonElement | undefined;
  /** El único botón principal del pie (el otro es "Cancelar" o "Cerrar"). */
  const botonPrincipal = () =>
    [...panel()!.querySelectorAll('button')].find((b) => !/Cancelar|Cerrar/.test(plano(b)));
  /** El botón principal cuando cobra con una tarjeta ("Pagar $X" o "Procesando el pago…"). */
  const botonPagar = () => {
    const principal = botonPrincipal();
    return principal && /^(Pagar \$|Procesando el pago)/.test(plano(principal)) ? principal : undefined;
  };
  const radios = () => [...panel()!.querySelectorAll<HTMLInputElement>('input[type=radio]')];
  const marcadas = () => radios().map((r) => r.checked);
  const otroMedio = () =>
    panel()!.querySelector<HTMLInputElement>('[data-testid=opcion-otro-medio] input')!;
  /** El texto que un lector de pantalla anuncia como descripción del diálogo al abrirlo. */
  const descripcionAccesible = () =>
    plano(document.getElementById(panel()!.getAttribute('aria-describedby') ?? ''));
  const esPagoEnLinea = (r: { method: string; url: string }) =>
    r.method === 'POST' && r.url.endsWith('/pago-en-linea');
  const seccion = () => panel()!.querySelector('[data-testid=pago-tarjetas]');
  const avisoTarjeta = () => plano(panel()!.querySelector('[data-testid=aviso-tarjeta]'));
  const esPagoTarjeta = (r: { method: string; url: string }) =>
    r.method === 'POST' && r.url.endsWith('/pago-con-tarjeta');

  async function asentar(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /**
   * Abre la página, pulsa "Pagar cuota" de la cuota 2 y responde la pasarela. Con `lista` responde también la
   * lista de tarjetas (un `number` es el estado HTTP con el que falla); con `null` la deja pendiente.
   */
  async function abrirDialogo(
    activa: { pasarela: string; tarjetas?: unknown } = { pasarela: 'openpay', tarjetas: CONFIG },
    lista: Tarjeta[] | number | null = TARJETAS,
  ): Promise<void> {
    fixture = TestBed.createComponent(CreditoDetallePage);
    fixture.componentRef.setInput('id', ID);
    fixture.detectChanges();
    backend
      .expectOne(`/api/creditos/${ID}`)
      .flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) }));
    fixture.detectChanges();
    raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
    backend.match(URL_PASARELA).forEach((p) => p.flush(activa));
    await asentar();
    if (typeof lista === 'number') {
      backend
        .expectOne(URL_TARJETAS)
        .flush({ codigo: 'ERROR_INTERNO', mensaje: 'x' }, { status: lista, statusText: 'x' });
    } else if (lista !== null) {
      backend.expectOne(URL_TARJETAS).flush(lista);
    }
    await asentar();
  }

  async function pulsar(elemento: HTMLElement): Promise<void> {
    elemento.click();
    await asentar();
  }

  /** Vuelve a pulsar "Pagar cuota" en el cupón y responde la lista (la pasarela ya quedó guardada). */
  async function reabrir(): Promise<void> {
    await pulsar(raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!);
    backend.expectOne(URL_TARJETAS).flush(TARJETAS);
    await asentar();
  }

  /** Pulsa "Pagar $X" y devuelve la petición de pago. */
  async function pagar(): Promise<TestRequest> {
    botonPagar()!.click();
    await asentar();
    return backend.expectOne(esPagoTarjeta);
  }

  async function responder(peticion: TestRequest, cuerpo: object): Promise<void> {
    peticion.flush(cuerpo);
    await asentar();
  }

  async function fallar(peticion: TestRequest, status: number, codigo: string, mensaje: string) {
    peticion.flush({ codigo, mensaje }, { status, statusText: 'x' });
    await asentar();
  }

  beforeEach(() => {
    Object.values(sonner).forEach((f) => f.mockClear());
    navegador.irA.mockClear();
    openpay.preparar.mockReset().mockResolvedValue(undefined);
    openpay.sesionDispositivo.mockReset().mockReturnValue('dispositivo-falso');
    openpay.crearToken.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
        { provide: NAVEGADOR, useValue: navegador },
        { provide: OpenpayService, useValue: openpay },
        { provide: RELOJ, useValue: () => Date.parse('2027-02-20T12:00:00-05:00') },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    irARuta = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });
  afterEach(() => {
    // Un pago aprobado recarga el crédito: la recarga que ninguna prueba respondió se contesta aquí.
    backend
      .match(`/api/creditos/${ID}`)
      .forEach((p) => p.flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) })));
    backend.match(URL_PASARELA).forEach((p) => p.flush({ pasarela: 'simulada' }));
    backend.verify();
  });

  describe('estados del selector', () => {
    it('con tarjetas las lista con marca, terminación y vencimiento, elige la primera y prepara Openpay.js', async () => {
      await abrirDialogo();

      expect(openpay.preparar).toHaveBeenCalledWith(CONFIG);
      const opciones = [...panel()!.querySelectorAll<HTMLLabelElement>('[data-testid=opcion-tarjeta]')];
      expect(opciones).toHaveLength(2);
      expect(plano(opciones[0])).toContain('visa');
      expect(plano(opciones[0])).toContain('•••• 1234');
      expect(plano(opciones[0])).toContain('terminada en 1234');
      expect(plano(opciones[0])).toContain('vence 04/29');
      expect(plano(opciones[1])).toContain('mastercard');
      expect(plano(opciones[1])).toContain('vence 11/30');
      const otro = plano(panel()!.querySelector('[data-testid=opcion-otro-medio]'));
      expect(otro).toContain('Otro medio de pago');
      expect(otro).toContain('Tarjeta nueva, PSE o efectivo, en Openpay');
      expect(marcadas()).toEqual([true, false, false]);
      expect(new Set(radios().map((r) => r.name)).size).toBe(1);
      expect(plano(botonPagar()!)).toBe('Pagar $519.349,00');
      expect(botonPagar()!.disabled).toBe(false);
      // Un solo botón principal y ningún separador.
      expect(panel()!.querySelectorAll('button')).toHaveLength(2);
      expect(boton('Continuar a Openpay')).toBeUndefined();
      expect(panel()!.querySelector('[role=separator]')).toBeNull();
      // El selector tiene su formulario (para el dispositivo) y hay una región aria-live siempre presente.
      expect(panel()!.querySelector('form#formulario-pago-tarjeta')).not.toBeNull();
      expect(panel()!.querySelector('[data-testid=aviso-tarjeta][aria-live=polite]')).not.toBeNull();
    });

    it('mientras Openpay.js no esté listo el botón queda deshabilitado, y se habilita al estarlo', async () => {
      let listo!: () => void;
      openpay.preparar.mockReturnValue(new Promise<void>((resolver) => (listo = resolver)));
      await abrirDialogo();
      expect(botonPagar()!.disabled).toBe(true);

      listo();
      await asentar();
      expect(botonPagar()!.disabled).toBe(false);
    });

    it('sin tarjetas guardadas lo dice, enlaza a /tarjetas y ofrece solo la página de Openpay', async () => {
      await abrirDialogo(undefined, []);

      expect(plano(panel()!.querySelector('[data-testid=sin-tarjetas]'))).toContain(
        'Todavía no tiene tarjetas guardadas.',
      );
      const enlace = [...panel()!.querySelectorAll('a')].find((a) =>
        a.textContent?.includes('Guardar una tarjeta'),
      )!;
      expect(enlace.getAttribute('href')).toBe('/tarjetas');
      expect(radios()).toHaveLength(0);
      expect(botonPagar()).toBeUndefined();
      expect(boton('Continuar a Openpay')!.disabled).toBe(false);
    });

    it('mientras carga la lista muestra un esqueleto, sin opciones y con el botón deshabilitado', async () => {
      await abrirDialogo(undefined, null);

      expect(panel()!.querySelector('[role=status]')?.textContent).toContain('Cargando sus tarjetas');
      expect(radios()).toHaveLength(0);
      expect(botonPagar()!.disabled).toBe(true);
      await pulsar(botonPagar()!);
      backend.expectNone(esPagoTarjeta);
      backend.expectNone(esPagoEnLinea);

      // Al llegar la lista queda el cobro con la primera tarjeta, y todavía no se ha cobrado nada.
      backend.expectOne(URL_TARJETAS).flush(TARJETAS);
      await asentar();
      expect(marcadas()).toEqual([true, false, false]);
      expect(botonPagar()!.disabled).toBe(false);
      backend.expectNone(esPagoTarjeta);
    });

    it('si la lista falla muestra un mensaje corto y deja la página de Openpay disponible', async () => {
      await abrirDialogo(undefined, 500);

      expect(avisoTarjeta()).toContain('No se pudieron cargar sus tarjetas guardadas');
      expect(radios()).toHaveLength(0);
      expect(boton('Continuar a Openpay')!.disabled).toBe(false);
    });

    it('si Openpay.js no carga muestra un mensaje corto y deja la página de Openpay disponible', async () => {
      openpay.preparar.mockRejectedValue(new Error('no cargó'));
      await abrirDialogo();

      expect(avisoTarjeta()).toContain('No se pudo preparar el pago con tarjeta guardada');
      expect(radios()).toHaveLength(0);
      expect(boton('Continuar a Openpay')!.disabled).toBe(false);
    });

    it('la opción elegida se olvida al cerrar y volver a abrir el diálogo', async () => {
      await abrirDialogo();
      await pulsar(otroMedio());
      expect(boton('Continuar a Openpay')).toBeDefined();

      await pulsar(boton('Cancelar')!);
      await reabrir();

      expect(marcadas()).toEqual([true, false, false]);
      expect(plano(botonPagar()!)).toBe('Pagar $519.349,00');
    });

    it.each([
      ['con el selector', { pasarela: 'openpay', tarjetas: CONFIG }, TARJETAS],
      ['sin el selector', { pasarela: 'openpay', tarjetas: null }, null],
    ])('%s, la descripción accesible del diálogo incluye el monto', async (_nombre, activa, lista) => {
      await abrirDialogo(activa, lista);

      expect(descripcionAccesible()).toContain('$519.349,00');
      expect(descripcionAccesible()).toContain('Cuota de $519.348,94, redondeada al peso.');
    });
  });

  describe('sin tarjetas disponibles el diálogo no cambia', () => {
    it.each([
      ['pasarela simulada', { pasarela: 'simulada', tarjetas: null }],
      ['Openpay con tarjetas nulas', { pasarela: 'openpay', tarjetas: null }],
      ['Openpay sin el campo tarjetas', { pasarela: 'openpay' }],
    ])('%s: no hay sección, ni lista, ni Openpay.js', async (_nombre, activa) => {
      await abrirDialogo(activa, null);

      expect(dialogoAbierto()).toBe(true);
      expect(seccion()).toBeNull();
      expect(radios()).toHaveLength(0);
      expect(plano(panel())).not.toContain('tarjeta guardada');
      expect(panel()!.querySelector('[role=separator]')).toBeNull();
      expect(openpay.preparar).not.toHaveBeenCalled();
      backend.expectNone(URL_TARJETAS);
      expect(boton(activa.pasarela === 'openpay' ? 'Continuar a Openpay' : 'Pagar cuota')).toBeDefined();
    });
  });

  describe('al pagar', () => {
    it('envía solo el id de la tarjeta elegida y el del dispositivo, tomado del formulario del diálogo', async () => {
      await abrirDialogo();
      await pulsar(radios()[1]);

      const peticion = await pagar();

      expect(peticion.request.url).toBe(URL_PAGO);
      expect(peticion.request.body).toEqual({ tarjetaId: 't2', deviceSessionId: 'dispositivo-falso' });
      expect(openpay.sesionDispositivo).toHaveBeenCalledWith('formulario-pago-tarjeta');
      expect(document.getElementById('formulario-pago-tarjeta')).not.toBeNull();
      await responder(peticion, intento());
    });

    it('mientras viaja el botón dice "Procesando el pago…", el diálogo no se cierra y no se envía otro pago', async () => {
      await abrirDialogo();
      const peticion = await pagar();

      expect(plano(botonPagar()!)).toBe('Procesando el pago…');
      expect(botonPagar()!.disabled).toBe(true);
      expect(botonPagar()!.getAttribute('aria-busy')).toBe('true');
      expect(boton('Cancelar')!.disabled).toBe(true);
      expect(radios().every((r) => r.disabled)).toBe(true);
      botonPagar()!.click();
      await asentar();
      backend.expectNone(esPagoTarjeta);

      await responder(peticion, intento({ estado: 'RECHAZADO', motivo: 'Fondos insuficientes.' }));
      expect(boton('Cancelar')!.disabled).toBe(false);
    });

    it('APROBADO avisa, cierra el diálogo y recarga el crédito', async () => {
      await abrirDialogo();
      await responder(await pagar(), intento());

      expect(sonner.success).toHaveBeenCalledWith('Pago aprobado. La cuota 2 quedó pagada.');
      expect(dialogoAbierto()).toBe(false);
      backend
        .expectOne(`/api/creditos/${ID}`)
        .flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      await asentar();
      expect(navegador.irA).not.toHaveBeenCalled();
      expect(irARuta).not.toHaveBeenCalled();
    });

    it('PENDIENTE con URL https (3D Secure) envía el navegador a esa dirección', async () => {
      await abrirDialogo();
      const url = 'https://banco-de-prueba.example/3ds/abc';
      await responder(await pagar(), intento({ estado: 'PENDIENTE', urlPago: url }));

      expect(navegador.irA).toHaveBeenCalledExactlyOnceWith(url);
      // Si el cliente vuelve con "atrás", el botón no queda ocupado para siempre.
      expect(botonPagar()!.disabled).toBe(false);
      expect(dialogoAbierto()).toBe(true);
    });

    it.each([
      ['una dirección http', 'http://banco-de-prueba.example/3ds'],
      ['una dirección con credenciales', 'https://usuario:clave@banco-de-prueba.example/3ds'],
      ['un javascript:', 'javascript:alert(1)'],
      ['una ruta relativa', '/creditos/pagos/x'],
    ])('PENDIENTE con %s se rechaza sin navegar', async (_nombre, url) => {
      await abrirDialogo();
      await responder(await pagar(), intento({ estado: 'PENDIENTE', urlPago: url }));

      expect(navegador.irA).not.toHaveBeenCalled();
      expect(irARuta).not.toHaveBeenCalled();
      expect(avisoTarjeta()).toContain(MENSAJE_URL_PAGO_INVALIDA);
      expect(botonPagar()!.disabled).toBe(false);
    });

    it('PENDIENTE sin URL navega a la página de retorno del intento', async () => {
      await abrirDialogo();
      await responder(
        await pagar(),
        intento({ estado: 'PENDIENTE', motivo: 'Estamos confirmando el pago con Openpay…' }),
      );

      expect(irARuta).toHaveBeenCalledExactlyOnceWith(['/creditos', 'pagos', INTENTO]);
      expect(navegador.irA).not.toHaveBeenCalled();
    });

    it('RECHAZADO muestra el motivo en el diálogo y deja elegir otra tarjeta', async () => {
      await abrirDialogo();
      await responder(
        await pagar(),
        intento({ estado: 'RECHAZADO', motivo: 'La tarjeta fue rechazada por el banco.' }),
      );

      expect(dialogoAbierto()).toBe(true);
      expect(avisoTarjeta()).toContain('La tarjeta fue rechazada por el banco.');
      expect(botonPagar()!.disabled).toBe(false);
      expect(sonner.success).not.toHaveBeenCalled();
      backend.expectNone(`/api/creditos/${ID}`);
    });

    it('RECHAZADO sin motivo usa un texto general', async () => {
      await abrirDialogo();
      await responder(await pagar(), intento({ estado: 'RECHAZADO' }));

      expect(avisoTarjeta()).toContain('El pago no fue aprobado');
    });

    it('si el formulario no puede dar el dispositivo avisa y no envía el pago', async () => {
      await abrirDialogo();
      openpay.sesionDispositivo.mockImplementation(() => {
        throw new Error('sin Openpay');
      });
      botonPagar()!.click();
      await asentar();

      backend.expectNone(esPagoTarjeta);
      expect(avisoTarjeta()).toContain('No se pudo preparar el pago con tarjeta guardada');
    });
  });

  describe('errores del pago con tarjeta', () => {
    it.each([
      [409, 'TARJETAS_NO_DISPONIBLES', 'Las tarjetas guardadas no están disponibles.'],
      [409, 'PAGO_EN_CURSO', 'Ya se está preparando un pago para esta cuota.'],
      [
        409,
        'PAGINA_DE_PAGO_ABIERTA',
        'Openpay no permitió cerrar la página de pago que esta cuota tiene abierta. Elija «Otro medio de pago» para terminar el pago allí, o intente de nuevo después del 22 de diciembre a las 3:45 p. m.',
      ],
      [422, 'CUOTA_FUERA_DE_ORDEN', 'Debe pagar primero la cuota 1.'],
      [404, 'CREDITO_NO_ENCONTRADO', 'No encontramos este crédito.'],
      [400, 'DATOS_INVALIDOS', 'Los datos del pago no son válidos.'],
      [503, 'PASARELA_NO_DISPONIBLE', 'Openpay no está disponible en este momento.'],
    ])('%i %s muestra su mensaje y deja el diálogo y la opción de la página de Openpay', async (status, codigo, mensaje) => {
      await abrirDialogo();
      await fallar(await pagar(), status, codigo, mensaje);

      expect(dialogoAbierto()).toBe(true);
      expect(avisoTarjeta()).toContain(mensaje);
      expect(botonPagar()!.disabled).toBe(false);
      expect(otroMedio().disabled).toBe(false);
      expect(sonner.success).not.toHaveBeenCalled();
    });

    it('404 TARJETA_NO_ENCONTRADA recarga la lista y no pasa a cobrar otra tarjeta sin que el cliente la elija', async () => {
      await abrirDialogo();
      // Se paga con la tarjeta predeterminada, sin haber marcado ninguna.
      await fallar(await pagar(), 404, 'TARJETA_NO_ENCONTRADA', 'No encontramos esa tarjeta.');

      expect(avisoTarjeta()).toContain('No encontramos esa tarjeta.');
      backend.expectOne(URL_TARJETAS).flush([TARJETAS[1]]);
      await asentar();
      const opciones = panel()!.querySelectorAll('[data-testid=opcion-tarjeta]');
      expect(opciones).toHaveLength(1);
      expect(plano(opciones[0])).toContain('mastercard');
      expect(marcadas()).toEqual([false, false]);
      expect(botonPagar()!.disabled).toBe(true);
      await pulsar(botonPagar()!);
      backend.expectNone(esPagoTarjeta);
      backend.expectNone(esPagoEnLinea);

      await pulsar(radios()[0]);
      expect(botonPagar()!.disabled).toBe(false);
      const peticion = await pagar();
      expect(peticion.request.body).toEqual({ tarjetaId: 't2', deviceSessionId: 'dispositivo-falso' });
      await responder(peticion, intento());
    });

    it('404 TARJETA_NO_ENCONTRADA sin más tarjetas deja la página de Openpay y el enlace a /tarjetas', async () => {
      await abrirDialogo();
      await fallar(await pagar(), 404, 'TARJETA_NO_ENCONTRADA', 'No encontramos esa tarjeta.');
      backend.expectOne(URL_TARJETAS).flush([]);
      await asentar();

      expect(radios()).toHaveLength(0);
      expect(boton('Continuar a Openpay')!.disabled).toBe(false);
      expect(panel()!.querySelector('[data-testid=sin-tarjetas] a')?.getAttribute('href')).toBe(
        '/tarjetas',
      );
    });

    it('un error sin el formato conocido muestra el mensaje general', async () => {
      await abrirDialogo();
      (await pagar()).error(new ProgressEvent('error'));
      await asentar();

      expect(avisoTarjeta()).not.toBe('');
      expect(dialogoAbierto()).toBe(true);
      expect(botonPagar()!.disabled).toBe(false);
    });
  });

  describe('la opción de la página de Openpay', () => {
    /** Marca "Otro medio de pago", pulsa "Continuar a Openpay" y devuelve la petición de inicio. */
    async function iniciarEnLinea(): Promise<TestRequest> {
      await pulsar(otroMedio());
      await pulsar(botonPrincipal()!);
      return backend.expectOne(esPagoEnLinea);
    }

    it('"Otro medio de pago" cambia el botón a "Continuar a Openpay" e inicia el pago en línea', async () => {
      await abrirDialogo();
      await pulsar(otroMedio());
      expect(marcadas()).toEqual([false, false, true]);
      expect(plano(botonPrincipal()!)).toBe('Continuar a Openpay');

      await pulsar(botonPrincipal()!);
      const inicio = backend.expectOne(esPagoEnLinea);
      backend.expectNone(esPagoTarjeta);
      expect(radios().every((r) => r.disabled)).toBe(true);
      expect(boton('Cancelar')!.disabled).toBe(true);
      inicio.flush(intento({ estado: 'PENDIENTE', urlPago: 'https://sandbox-dashboard.openpay.co/p/1' }));
      await asentar();
      expect(navegador.irA).toHaveBeenCalledWith('https://sandbox-dashboard.openpay.co/p/1');
    });

    it('el rechazo de una tarjeta desaparece al iniciar el pago en la página, y su error al pagar con tarjeta', async () => {
      await abrirDialogo();
      await responder(
        await pagar(),
        intento({ estado: 'RECHAZADO', motivo: 'La tarjeta fue rechazada por el banco.' }),
      );

      const inicio = await iniciarEnLinea();
      expect(avisoTarjeta()).toBe('');
      await fallar(inicio, 503, 'PASARELA_NO_DISPONIBLE', 'Openpay no está disponible.');
      expect(plano(panel())).toContain('Openpay no está disponible.');
      expect(plano(botonPrincipal()!)).toBe('Reintentar');

      await pulsar(radios()[0]);
      const peticion = await pagar();
      expect(plano(panel())).not.toContain('Openpay no está disponible.');
      await responder(peticion, intento());
    });

    it.each([
      ['Openpay.js no cargó', () => openpay.preparar.mockRejectedValue(new Error('no cargó')), TARJETAS],
      ['la lista falló', () => undefined, 500],
    ])('con un pago en curso (y %s) solo quedan su aviso y "Cerrar"', async (_nombre, preparar, lista) => {
      preparar();
      await abrirDialogo(undefined, lista);
      expect(avisoTarjeta()).not.toBe('');

      await pulsar(botonPrincipal()!);
      await responder(
        backend.expectOne(esPagoEnLinea),
        intento({ estado: 'PENDIENTE', motivo: 'Ya generó una referencia de efectivo.' }),
      );

      expect(plano(panel()!.querySelector('[data-testid=aviso-en-curso]'))).toContain(
        'Ya generó una referencia de efectivo.',
      );
      expect(avisoTarjeta()).toBe('');
      expect(radios()).toHaveLength(0);
      expect([...panel()!.querySelectorAll('button')].map((b) => plano(b))).toEqual(['Cerrar']);
    });
  });
});
