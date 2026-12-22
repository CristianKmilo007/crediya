import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { errorInterceptor } from '@/core/http/error.interceptor';

import {
  ErrorCargaOpenpay,
  ErrorTarjetaOpenpay,
  OpenpayService,
} from '../data-access/openpay.service';
import { MENSAJE_LIMITE_TARJETAS, Tarjeta } from '../models/tarjeta.model';
import { TarjetasPage, URL_TARJETAS_DE_PRUEBA } from './tarjetas-page';

const CONFIG = { merchantId: 'm-prueba', llavePublica: 'pk_prueba', sandbox: true };
const URL_PASARELA = '/api/creditos/pagos/pasarela';
const URL_TARJETAS = '/api/creditos/tarjetas';

function tarjeta(parcial: Partial<Tarjeta> = {}): Tarjeta {
  return {
    id: 't1',
    marca: 'visa',
    terminacion: '1234',
    titular: 'TITULAR DE PRUEBA',
    mesVencimiento: 4,
    anioVencimiento: 2029,
    banco: 'Banco de prueba',
    tipo: 'credit',
    ...parcial,
  };
}

describe('TarjetasPage', () => {
  let fixture: ComponentFixture<TarjetasPage>;
  let backend: HttpTestingController;
  const openpay = {
    preparar: vi.fn(),
    sesionDispositivo: vi.fn(),
    crearToken: vi.fn(),
  };

  const raiz = () => fixture.nativeElement as HTMLElement;
  const plano = (el: Element | null) => (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const overlay = () => document.querySelector('.cdk-overlay-container') as HTMLElement;
  const panel = () => overlay().querySelector<HTMLElement>('[role=alertdialog]');
  const dialogoAbierto = () => panel()?.getAttribute('data-state') === 'open';
  const botonDelDialogo = (nombre: string) =>
    [...panel()!.querySelectorAll('button')].find((b) => b.textContent?.includes(nombre))!;
  const aviso = () => plano(raiz().querySelector('[data-testid=aviso]'));
  const campo = (marca: string) =>
    raiz().querySelector<HTMLInputElement>(`input[data-openpay-card=${marca}]`)!;
  const botonGuardar = () =>
    [...raiz().querySelectorAll('button')].find((b) => b.textContent?.includes('Guardar tarjeta'))!;

  async function asentar(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** Abre la página y responde la pasarela y la lista. */
  async function abrir(config: unknown = CONFIG, lista: Tarjeta[] = []): Promise<void> {
    backend.expectOne(URL_PASARELA).flush({ pasarela: 'openpay', tarjetas: config });
    if (config !== null) {
      backend.expectOne(URL_TARJETAS).flush(lista);
    }
    await asentar();
  }

  /** Escribe los datos falsos de una tarjeta en los campos (como lo haría el cliente). */
  function escribirTarjeta(): void {
    campo('holder_name').value = 'TITULAR DE PRUEBA';
    campo('card_number').value = '0000 0000 0000 0000';
    campo('expiration_month').value = '01';
    campo('expiration_year').value = '30';
    campo('cvv2').value = '000';
  }

  async function enviar(): Promise<void> {
    raiz()
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { cancelable: true }));
    // Deja correr la cadena de promesas del envío (preparar, dispositivo, token) antes de mirar la pantalla.
    await new Promise((resolver) => setTimeout(resolver));
    await asentar();
  }

  beforeEach(() => {
    openpay.preparar.mockReset().mockResolvedValue(undefined);
    openpay.sesionDispositivo.mockReset().mockReturnValue('dispositivo-falso');
    openpay.crearToken.mockReset().mockResolvedValue('tok_falso');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: OpenpayService, useValue: openpay },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TarjetasPage);
    fixture.detectChanges();
  });

  afterEach(() => backend.verify());

  describe('estados', () => {
    it('muestra esqueletos con un texto para lectores de pantalla mientras carga', () => {
      expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
      expect(raiz().querySelector('[role=status]')?.textContent).toContain('Cargando sus tarjetas');
      backend.expectOne(URL_PASARELA).flush({ pasarela: 'simulada', tarjetas: null });
    });

    it('sin tarjetas disponibles lo dice, sin formulario, sin pedir la lista y sin cargar Openpay.js', async () => {
      await abrir(null);

      expect(plano(raiz())).toContain('Guardar tarjetas no está disponible en este ambiente.');
      expect(raiz().querySelector('form')).toBeNull();
      expect(openpay.preparar).not.toHaveBeenCalled();
      backend.expectNone(URL_TARJETAS);
    });

    it('un error al cargar muestra la alerta y "Reintentar" vuelve a pedir la lista', async () => {
      backend.expectOne(URL_PASARELA).flush({ pasarela: 'openpay', tarjetas: CONFIG });
      backend
        .expectOne(URL_TARJETAS)
        .flush(
          { codigo: 'ERROR_INTERNO', mensaje: 'Falló la lista.' },
          { status: 500, statusText: 'x' },
        );
      await asentar();

      expect(raiz().querySelector('z-alert')?.textContent).toContain('Falló la lista.');
      [...raiz().querySelectorAll('button')]
        .find((b) => b.textContent?.includes('Reintentar'))!
        .click();
      // La pasarela ya está guardada: solo se vuelve a pedir la lista.
      backend.expectOne(URL_TARJETAS).flush([tarjeta()]);
      await asentar();

      expect(raiz().querySelector('z-alert')).toBeNull();
      expect(raiz().querySelectorAll('[data-testid=tarjeta]')).toHaveLength(1);
    });

    it('sin tarjetas guardadas muestra el estado vacío y el formulario', async () => {
      await abrir(CONFIG, []);

      expect(plano(raiz())).toContain('Todavía no tiene tarjetas guardadas.');
      expect(raiz().querySelector('form')).not.toBeNull();
    });

    it('con tarjetas las lista: marca, terminación, titular, vencimiento, banco y tipo', async () => {
      await abrir(CONFIG, [tarjeta()]);

      const item = plano(raiz().querySelector('[data-testid=tarjeta]'));
      expect(item).toContain('visa');
      expect(item).toContain('•••• 1234');
      expect(item).toContain('TITULAR DE PRUEBA');
      expect(item).toContain('Vence 04/29');
      expect(item).toContain('Banco de prueba · Crédito');
    });

    it('una tarjeta con datos faltantes se dibuja sin inventar nada', async () => {
      await abrir(CONFIG, [
        tarjeta({
          marca: null,
          terminacion: null,
          titular: null,
          mesVencimiento: null,
          banco: null,
          tipo: null,
        }),
      ]);

      const item = plano(raiz().querySelector('[data-testid=tarjeta]'));
      expect(item).toContain('Tarjeta');
      expect(item).not.toContain('Vence');
      expect(item).not.toContain('••••');
      expect(raiz().querySelector('[data-testid=tarjeta-detalle]')).toBeNull();
    });
  });

  describe('aviso de privacidad y modo de prueba', () => {
    it('explica que los datos van directo a Openpay', async () => {
      await abrir();
      expect(plano(raiz().querySelector('[data-testid=privacidad]'))).toBe(
        'Los datos de la tarjeta van directo a Openpay. CrediYa solo guarda una referencia para cobrarle.',
      );
    });

    it('en sandbox avisa y enlaza las tarjetas de prueba de forma segura', async () => {
      await abrir();
      const modo = raiz().querySelector('[data-testid=modo-prueba]')!;
      expect(plano(modo)).toContain('Modo de prueba: use una tarjeta de prueba de Openpay.');
      const enlace = modo.querySelector('a')!;
      expect(enlace.getAttribute('href')).toBe(URL_TARJETAS_DE_PRUEBA);
      expect(enlace.getAttribute('target')).toBe('_blank');
      expect(enlace.getAttribute('rel')).toBe('noopener noreferrer');
    });

    it('fuera de sandbox no muestra el aviso de modo de prueba', async () => {
      await abrir({ ...CONFIG, sandbox: false });
      expect(raiz().querySelector('[data-testid=modo-prueba]')).toBeNull();
    });
  });

  describe('formulario', () => {
    beforeEach(() => abrir());

    it('los campos llevan data-openpay-card y autocomplete, sin name ni enlace a Angular', () => {
      const esperado: Record<string, string> = {
        holder_name: 'cc-name',
        card_number: 'cc-number',
        expiration_month: 'cc-exp-month',
        expiration_year: 'cc-exp-year',
        cvv2: 'cc-csc',
      };
      for (const [marca, autocomplete] of Object.entries(esperado)) {
        const input = campo(marca);
        expect(input.getAttribute('autocomplete')).toBe(autocomplete);
        expect(input.hasAttribute('name')).toBe(false);
        expect(input.hasAttribute('ng-reflect-model')).toBe(false);
        // Cada campo tiene su etiqueta.
        expect(raiz().querySelector(`label[for=${input.id}]`)).not.toBeNull();
      }
      expect(campo('card_number').getAttribute('inputmode')).toBe('numeric');
      expect(raiz().querySelectorAll('form [data-openpay-card]')).toHaveLength(5);
    });

    it('al enviar crea el token, guarda solo token y dispositivo, recarga la lista y avisa', async () => {
      escribirTarjeta();
      await enviar();

      expect(openpay.sesionDispositivo).toHaveBeenCalledWith('formulario-tarjeta');
      expect(openpay.crearToken).toHaveBeenCalledWith('formulario-tarjeta');
      const peticion = backend.expectOne((r) => r.method === 'POST' && r.url === URL_TARJETAS);
      expect(peticion.request.body).toEqual({
        tokenId: 'tok_falso',
        deviceSessionId: 'dispositivo-falso',
      });
      peticion.flush(tarjeta(), { status: 201, statusText: 'Created' });
      await asentar();

      backend.expectOne((r) => r.method === 'GET' && r.url === URL_TARJETAS).flush([tarjeta()]);
      await asentar();
      expect(raiz().querySelectorAll('[data-testid=tarjeta]')).toHaveLength(1);
      expect(aviso()).toContain('Tarjeta guardada.');
      expect(botonGuardar().hasAttribute('disabled')).toBe(false);
    });

    it('tras guardar con éxito borra todos los campos', async () => {
      escribirTarjeta();
      await enviar();
      backend
        .expectOne((r) => r.method === 'POST')
        .flush(tarjeta(), { status: 201, statusText: 'x' });
      await asentar();
      backend.expectOne((r) => r.method === 'GET').flush([tarjeta()]);

      for (const marca of [
        'holder_name',
        'card_number',
        'expiration_month',
        'expiration_year',
        'cvv2',
      ]) {
        expect(campo(marca).value).toBe('');
      }
    });

    it('el botón queda deshabilitado y ocupado mientras guarda, y un segundo envío se ignora', async () => {
      escribirTarjeta();
      let terminar: (id: string) => void = () => undefined;
      openpay.crearToken.mockReturnValue(new Promise<string>((r) => (terminar = r)));
      await enviar();

      expect(botonGuardar().hasAttribute('disabled')).toBe(true);
      expect(botonGuardar().getAttribute('aria-busy')).toBe('true');
      await enviar();
      expect(openpay.crearToken).toHaveBeenCalledTimes(1);

      terminar('tok_falso');
      await asentar();
      backend
        .expectOne((r) => r.method === 'POST')
        .flush(tarjeta(), { status: 201, statusText: 'x' });
      await asentar();
      backend.expectOne((r) => r.method === 'GET').flush([]);
    });

    it('un error de Openpay.js muestra su mensaje, no llama a cartera y borra número y CVV', async () => {
      escribirTarjeta();
      openpay.crearToken.mockRejectedValue(
        new ErrorTarjetaOpenpay('La tarjeta está vencida.', 2005),
      );
      await enviar();

      expect(aviso()).toContain('La tarjeta está vencida.');
      backend.expectNone((r) => r.method === 'POST');
      expect(campo('card_number').value).toBe('');
      expect(campo('cvv2').value).toBe('');
      // El titular y el vencimiento se conservan para corregir sin reescribir todo.
      expect(campo('holder_name').value).toBe('TITULAR DE PRUEBA');
      expect(botonGuardar().hasAttribute('disabled')).toBe(false);
    });

    it('un error del backend (422) muestra su mensaje, recarga la lista y borra número y CVV', async () => {
      escribirTarjeta();
      await enviar();
      backend
        .expectOne((r) => r.method === 'POST')
        .flush(
          { codigo: 'TARJETA_RECHAZADA', mensaje: 'El banco rechazó la tarjeta.' },
          { status: 422, statusText: 'x' },
        );
      await asentar();

      expect(aviso()).toContain('El banco rechazó la tarjeta.');
      expect(campo('card_number').value).toBe('');
      expect(campo('cvv2').value).toBe('');
      backend.expectOne((r) => r.method === 'GET' && r.url === URL_TARJETAS).flush([]);
    });

    it('un 503 de la pasarela muestra el mensaje del backend', async () => {
      escribirTarjeta();
      await enviar();
      backend
        .expectOne((r) => r.method === 'POST')
        .flush(
          { codigo: 'PASARELA_NO_DISPONIBLE', mensaje: 'Openpay no responde en este momento.' },
          { status: 503, statusText: 'x' },
        );
      await asentar();

      expect(aviso()).toContain('Openpay no responde en este momento.');
      backend.expectOne((r) => r.method === 'GET').flush([]);
    });

    it('si Openpay.js no carga muestra un mensaje general y no llama a cartera', async () => {
      escribirTarjeta();
      openpay.preparar.mockRejectedValue(new ErrorCargaOpenpay());
      await enviar();

      expect(aviso()).toContain('No se pudo preparar el formulario de la tarjeta.');
      expect(openpay.crearToken).not.toHaveBeenCalled();
      backend.expectNone((r) => r.method === 'POST');
      expect(campo('card_number').value).toBe('');
    });

    it('los avisos van en una región aria-live que existe desde el principio', () => {
      const region = raiz().querySelector('[data-testid=aviso]')!;
      expect(region.getAttribute('aria-live')).toBe('polite');
    });
  });

  describe('carga de Openpay.js', () => {
    it('se prepara con los datos de la cuenta al llegar la configuración', async () => {
      await abrir();
      expect(openpay.preparar).toHaveBeenCalledWith(CONFIG);
    });

    it('mientras Openpay.js no está listo el botón está deshabilitado', async () => {
      openpay.preparar.mockReturnValue(new Promise<void>(() => undefined));
      await abrir();
      expect(botonGuardar().hasAttribute('disabled')).toBe(true);
    });

    it('si falla al iniciar avisa y deja reintentar al enviar', async () => {
      openpay.preparar.mockRejectedValueOnce(new ErrorCargaOpenpay());
      await abrir();

      expect(aviso()).toContain('No se pudo preparar el formulario');
      expect(botonGuardar().hasAttribute('disabled')).toBe(false);
    });
  });

  describe('límite', () => {
    it('con 10 tarjetas oculta el formulario y pide borrar una', async () => {
      const diez = Array.from({ length: 10 }, (_, i) => tarjeta({ id: `t${i}` }));
      await abrir(CONFIG, diez);

      expect(raiz().querySelector('form')).toBeNull();
      expect(plano(raiz().querySelector('[data-testid=limite]'))).toBe(MENSAJE_LIMITE_TARJETAS);
    });

    it('con 9 el formulario sigue disponible', async () => {
      await abrir(
        CONFIG,
        Array.from({ length: 9 }, (_, i) => tarjeta({ id: `t${i}` })),
      );
      expect(raiz().querySelector('form')).not.toBeNull();
    });
  });

  describe('borrar', () => {
    beforeEach(() =>
      abrir(CONFIG, [tarjeta({ id: 't1' }), tarjeta({ id: 't2', terminacion: '9999' })]),
    );

    const pulsarBorrar = async (n = 0) => {
      raiz().querySelectorAll<HTMLButtonElement>('[data-testid=tarjeta] button')[n].click();
      await asentar();
    };

    it('pide confirmar con la terminación y no borra nada todavía', async () => {
      await pulsarBorrar();

      expect(dialogoAbierto()).toBe(true);
      expect(plano(panel())).toContain('¿Borrar la tarjeta terminada en 1234?');
      backend.expectNone((r) => r.method === 'DELETE');
    });

    it('"Cancelar" cierra sin borrar', async () => {
      await pulsarBorrar();
      botonDelDialogo('Cancelar').click();
      await asentar();

      expect(dialogoAbierto()).toBe(false);
      backend.expectNone((r) => r.method === 'DELETE');
    });

    it('confirmar borra la tarjeta elegida, recarga la lista y avisa', async () => {
      await pulsarBorrar(1);
      expect(plano(panel())).toContain('terminada en 9999');
      botonDelDialogo('Borrar tarjeta').click();
      await asentar();

      const peticion = backend.expectOne((r) => r.method === 'DELETE');
      expect(peticion.request.url).toBe(`${URL_TARJETAS}/t2`);
      peticion.flush(null, { status: 204, statusText: 'No Content' });
      await asentar();

      backend
        .expectOne((r) => r.method === 'GET' && r.url === URL_TARJETAS)
        .flush([tarjeta({ id: 't1' })]);
      await asentar();
      expect(dialogoAbierto()).toBe(false);
      expect(raiz().querySelectorAll('[data-testid=tarjeta]')).toHaveLength(1);
      expect(aviso()).toContain('Tarjeta borrada.');
    });

    it('un 404 recarga la lista y muestra el mensaje del backend', async () => {
      await pulsarBorrar();
      botonDelDialogo('Borrar tarjeta').click();
      await asentar();
      backend
        .expectOne((r) => r.method === 'DELETE')
        .flush(
          { codigo: 'TARJETA_NO_ENCONTRADA', mensaje: 'La tarjeta no existe.' },
          { status: 404, statusText: 'x' },
        );
      await asentar();

      backend
        .expectOne((r) => r.method === 'GET' && r.url === URL_TARJETAS)
        .flush([tarjeta({ id: 't2' })]);
      await asentar();
      expect(aviso()).toContain('La tarjeta no existe.');
      expect(dialogoAbierto()).toBe(false);
      expect(raiz().querySelectorAll('[data-testid=tarjeta]')).toHaveLength(1);
    });
  });
});
