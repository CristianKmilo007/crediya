import { TestBed } from '@angular/core/testing';

import {
  CAMPO_SESION_DISPOSITIVO,
  ErrorCargaOpenpay,
  ErrorTarjetaOpenpay,
  mensajeDeErrorOpenpay,
  MENSAJE_TARJETA_ILEGIBLE,
  OpenpayService,
  OpenPayGlobal,
  TIEMPO_MAXIMO_SCRIPT_MS,
  URL_SCRIPT_OPENPAY,
  URL_SCRIPT_OPENPAY_DATOS,
} from './openpay.service';

const CONFIG = { merchantId: 'm-prueba', llavePublica: 'pk_prueba', sandbox: true };
type VentanaPrueba = Window & { OpenPay?: OpenPayGlobal };

/** Pruebas con un `OpenPay` falso: jsdom no descarga scripts, así que "cargarlos" es disparar su evento `load`. */
describe('OpenpayService', () => {
  let servicio: OpenpayService;
  let falso: {
    setId: ReturnType<typeof vi.fn>;
    setApiKey: ReturnType<typeof vi.fn>;
    setSandboxMode: ReturnType<typeof vi.fn>;
    token: { extractFormAndCreate: ReturnType<typeof vi.fn> };
    deviceData: { setup: ReturnType<typeof vi.fn> };
  };

  const scripts = () =>
    [...document.head.querySelectorAll<HTMLScriptElement>('script')].filter((s) =>
      s.src.includes('openpay'),
    );

  /** Dispara la carga del script `n` (0 o 1) y espera a que aparezca el siguiente si lo hay. */
  const terminarCarga = (n: number) => scripts()[n].dispatchEvent(new Event('load'));

  /** Carga los dos scripts con éxito (instalando el `OpenPay` falso al terminar el primero, como haría Openpay). */
  async function prepararConExito(): Promise<void> {
    const promesa = servicio.preparar(CONFIG);
    (window as VentanaPrueba).OpenPay = falso as unknown as OpenPayGlobal;
    terminarCarga(0);
    await vi.waitFor(() => expect(scripts()).toHaveLength(2));
    terminarCarga(1);
    await promesa;
  }

  beforeEach(() => {
    falso = {
      setId: vi.fn(),
      setApiKey: vi.fn(),
      setSandboxMode: vi.fn(),
      token: { extractFormAndCreate: vi.fn() },
      deviceData: { setup: vi.fn(() => 'dispositivo-falso') },
    };
    servicio = TestBed.inject(OpenpayService);
  });

  afterEach(() => {
    scripts().forEach((s) => s.remove());
    delete (window as VentanaPrueba).OpenPay;
    vi.useRealTimers();
  });

  it('no inyecta nada hasta que una pantalla pide prepararlo', () => {
    expect(scripts()).toHaveLength(0);
  });

  it('carga los dos scripts en orden, uno después del otro', async () => {
    const promesa = servicio.preparar(CONFIG);
    expect(scripts().map((s) => s.src)).toEqual([URL_SCRIPT_OPENPAY]);

    (window as VentanaPrueba).OpenPay = falso as unknown as OpenPayGlobal;
    terminarCarga(0);
    await vi.waitFor(() => expect(scripts()).toHaveLength(2));
    expect(scripts().map((s) => s.src)).toEqual([URL_SCRIPT_OPENPAY, URL_SCRIPT_OPENPAY_DATOS]);
    expect(scripts().every((s) => s.async === false)).toBe(true);

    terminarCarga(1);
    await promesa;
  });

  it('configura Openpay con el comercio, la llave pública y el modo de pruebas', async () => {
    await prepararConExito();
    expect(falso.setId).toHaveBeenCalledWith('m-prueba');
    expect(falso.setApiKey).toHaveBeenCalledWith('pk_prueba');
    expect(falso.setSandboxMode).toHaveBeenCalledWith(true);
  });

  it('prepara una sola vez: una segunda llamada no vuelve a inyectar scripts, pero sí configura', async () => {
    await prepararConExito();
    await servicio.preparar({ ...CONFIG, sandbox: false });

    expect(scripts()).toHaveLength(2);
    expect(falso.setSandboxMode).toHaveBeenLastCalledWith(false);
  });

  it('dos llamadas simultáneas comparten la misma carga', async () => {
    const a = servicio.preparar(CONFIG);
    const b = servicio.preparar(CONFIG);
    (window as VentanaPrueba).OpenPay = falso as unknown as OpenPayGlobal;
    terminarCarga(0);
    await vi.waitFor(() => expect(scripts()).toHaveLength(2));
    terminarCarga(1);
    await Promise.all([a, b]);
    expect(scripts()).toHaveLength(2);
  });

  it('si un script falla, rechaza con ErrorCargaOpenpay y el siguiente intento vuelve a cargar', async () => {
    const primera = servicio.preparar(CONFIG);
    scripts()[0].dispatchEvent(new Event('error'));
    await expect(primera).rejects.toBeInstanceOf(ErrorCargaOpenpay);
    expect(scripts()).toHaveLength(0);

    const segunda = servicio.preparar(CONFIG);
    expect(scripts()).toHaveLength(1);
    (window as VentanaPrueba).OpenPay = falso as unknown as OpenPayGlobal;
    terminarCarga(0);
    await vi.waitFor(() => expect(scripts()).toHaveLength(2));
    terminarCarga(1);
    await segunda;
  });

  it('si el script tarda demasiado, rechaza con ErrorCargaOpenpay', async () => {
    vi.useFakeTimers();
    const promesa = servicio.preparar(CONFIG);
    const resultado = expect(promesa).rejects.toBeInstanceOf(ErrorCargaOpenpay);
    vi.advanceTimersByTime(TIEMPO_MAXIMO_SCRIPT_MS);
    await resultado;
  });

  it('si los scripts cargan pero no dejan el objeto OpenPay, rechaza con ErrorCargaOpenpay', async () => {
    const promesa = servicio.preparar(CONFIG);
    terminarCarga(0);
    await vi.waitFor(() => expect(scripts()).toHaveLength(2));
    terminarCarga(1);
    await expect(promesa).rejects.toBeInstanceOf(ErrorCargaOpenpay);
  });

  it('crearToken entrega el id del token que Openpay.js crea con los campos del formulario', async () => {
    await prepararConExito();
    falso.token.extractFormAndCreate.mockImplementation((_id, alExito) =>
      alExito({ data: { id: 'tok_falso' } }),
    );

    await expect(servicio.crearToken('formulario-x')).resolves.toBe('tok_falso');
    expect(falso.token.extractFormAndCreate).toHaveBeenCalledWith(
      'formulario-x',
      expect.any(Function),
      expect.any(Function),
    );
  });

  it('crearToken rechaza con el mensaje en español según el error_code de Openpay', async () => {
    await prepararConExito();
    falso.token.extractFormAndCreate.mockImplementation((_id, _exito, alError) =>
      alError({ status: 422, data: { description: 'invalid card number', error_code: 2005 } }),
    );

    const fallo = await servicio.crearToken('formulario-x').catch((e: unknown) => e);
    expect(fallo).toBeInstanceOf(ErrorTarjetaOpenpay);
    expect((fallo as ErrorTarjetaOpenpay).mensaje).toBe('La tarjeta está vencida.');
    expect((fallo as ErrorTarjetaOpenpay).codigo).toBe(2005);
  });

  it('un error sin forma conocida rechaza con el mensaje general', async () => {
    await prepararConExito();
    falso.token.extractFormAndCreate.mockImplementation((_id, _exito, alError) => alError({}));

    const fallo = await servicio.crearToken('formulario-x').catch((e: unknown) => e);
    expect((fallo as ErrorTarjetaOpenpay).mensaje).toBe(MENSAJE_TARJETA_ILEGIBLE);
    expect((fallo as ErrorTarjetaOpenpay).codigo).toBeNull();
  });

  it('crearToken y sesionDispositivo fallan con ErrorCargaOpenpay si Openpay no está cargado', async () => {
    expect(() => servicio.sesionDispositivo('formulario-x')).toThrow(ErrorCargaOpenpay);
    await expect(servicio.crearToken('formulario-x')).rejects.toBeInstanceOf(ErrorCargaOpenpay);
  });

  it('sesionDispositivo pide el identificador con el campo oculto y lo guarda por formulario', async () => {
    await prepararConExito();

    expect(servicio.sesionDispositivo('formulario-x')).toBe('dispositivo-falso');
    expect(servicio.sesionDispositivo('formulario-x')).toBe('dispositivo-falso');
    expect(falso.deviceData.setup).toHaveBeenCalledTimes(1);
    expect(falso.deviceData.setup).toHaveBeenCalledWith('formulario-x', CAMPO_SESION_DISPOSITIVO);
  });

  it('no escribe nada en la consola', async () => {
    const espias = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      vi.spyOn(console, m).mockImplementation(() => undefined),
    );
    await prepararConExito();
    falso.token.extractFormAndCreate.mockImplementation((_id, _exito, alError) =>
      alError({ data: { error_code: 2004 } }),
    );
    await servicio.crearToken('formulario-x').catch(() => undefined);
    espias.forEach((e) => expect(e).not.toHaveBeenCalled());
    espias.forEach((e) => e.mockRestore());
  });
});

describe('mensajeDeErrorOpenpay', () => {
  it.each([
    [2004, 'El número de la tarjeta no es válido.'],
    [2007, 'El número de la tarjeta no es válido.'],
    [2005, 'La tarjeta está vencida.'],
    [2006, 'El código de seguridad no es válido.'],
    [2009, 'El código de seguridad no es válido.'],
    [1001, 'Revise los datos de la tarjeta.'],
    [9999, 'No se pudo leer la tarjeta. Revise los datos e intente otra vez.'],
    [null, 'No se pudo leer la tarjeta. Revise los datos e intente otra vez.'],
  ])('el código %s dice "%s"', (codigo, mensaje) => {
    expect(mensajeDeErrorOpenpay(codigo)).toBe(mensaje);
  });
});
