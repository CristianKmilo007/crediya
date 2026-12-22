import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { SessionStore } from '../auth/session.store';
import { ApiError, MENSAJE_SIN_CONEXION } from './api-error';
import { errorInterceptor } from './error.interceptor';

describe('errorInterceptor', () => {
  const sonner = { error: vi.fn() };
  const router = { url: '/creditos', navigate: vi.fn(() => Promise.resolve(true)) };
  let http: HttpClient;
  let backend: HttpTestingController;
  let sesion: SessionStore;

  /** Lanza la petición y devuelve una función que entrega el error recibido (o `undefined`). */
  function pedir(
    url: string,
    metodo: 'get' | 'post' = 'get',
  ): { error: () => ApiError | undefined } {
    let recibido: ApiError | undefined;
    const peticion = metodo === 'get' ? http.get(url) : http.post(url, {});
    peticion.subscribe({ error: (e: ApiError) => (recibido = e) });
    return { error: () => recibido };
  }

  beforeEach(() => {
    sessionStorage.clear();
    sonner.error.mockClear();
    router.navigate.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
        { provide: Router, useValue: router },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    sesion = TestBed.inject(SessionStore);
  });

  afterEach(() => backend.verify());

  it('traduce el cuerpo { codigo, mensaje, detalles } a un ApiError tipado', () => {
    const { error } = pedir('/api/solicitudes');
    backend.expectOne('/api/solicitudes').flush(
      {
        codigo: 'MONTO_FUERA_DE_RANGO',
        mensaje: 'El monto está fuera del rango.',
        detalles: ['monto: 1'],
      },
      { status: 422, statusText: 'Unprocessable Content' },
    );

    const e = error();
    expect(e).toBeInstanceOf(ApiError);
    expect(e).toMatchObject({
      status: 422,
      codigo: 'MONTO_FUERA_DE_RANGO',
      mensaje: 'El monto está fuera del rango.',
      detalles: ['monto: 1'],
      retryAfterSeconds: null,
    });
  });

  it('lee la cabecera Retry-After en un 429', () => {
    const { error } = pedir('/api/simulaciones');
    backend
      .expectOne('/api/simulaciones')
      .flush(
        { codigo: 'LIMITE_EXCEDIDO', mensaje: 'Demasiadas simulaciones.' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '42' } },
      );
    expect(error()).toMatchObject({
      status: 429,
      codigo: 'LIMITE_EXCEDIDO',
      retryAfterSeconds: 42,
      detalles: [],
    });
  });

  it('convierte un error de red en SIN_CONEXION con el mensaje para el usuario', () => {
    const { error } = pedir('/api/simulaciones');
    backend.expectOne('/api/simulaciones').error(new ProgressEvent('error'), { status: 0 });
    expect(error()).toMatchObject({
      status: 0,
      codigo: 'SIN_CONEXION',
      mensaje: MENSAJE_SIN_CONEXION,
    });
    expect(MENSAJE_SIN_CONEXION).toBe('No fue posible conectar con el servidor. Intente de nuevo.');
  });

  it('un 401 en una llamada normal cierra la sesión y manda al ingreso con returnUrl', () => {
    sesion.iniciar(respuestaLogin());
    const { error } = pedir('/api/creditos');
    backend
      .expectOne('/api/creditos')
      .flush(
        { codigo: 'NO_AUTENTICADO', mensaje: 'Debe ingresar.' },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(error()?.codigo).toBe('NO_AUTENTICADO');
    expect(sesion.isAuthenticated()).toBe(false);
    expect(router.navigate).toHaveBeenCalledWith(['/ingresar'], {
      queryParams: { returnUrl: '/creditos' },
    });
  });

  it('un 401 tardío de una petición enviada con otro token no cierra la sesión nueva', () => {
    sesion.iniciar(respuestaLogin()); // token A
    const { error } = pedir('/api/creditos');
    const peticionConA = backend.expectOne('/api/creditos');

    // El usuario sale y vuelve a entrar mientras la petición sigue en vuelo: ahora rige el token B.
    sesion.cerrar();
    sesion.iniciar({ ...respuestaLogin(), token: respuestaLogin('CLIENTE', 3600).token });
    const tokenB = sesion.token();

    peticionConA.flush(
      { codigo: 'NO_AUTENTICADO', mensaje: 'Debe ingresar.' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(error()?.codigo).toBe('NO_AUTENTICADO'); // la pantalla igual recibe el error
    expect(sesion.isAuthenticated()).toBe(true);
    expect(sesion.token()).toBe(tokenB);
    expect(router.navigate).not.toHaveBeenCalled();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 401 de una URL que no es de la API propia no cierra la sesión', () => {
    sesion.iniciar(respuestaLogin());
    // Un tercero (otro origen) y un recurso del mismo origen fuera de /api/.
    for (const url of ['https://terceros.example.com/api/datos', '/assets/config.json']) {
      const { error } = pedir(url);
      backend.expectOne(url).flush('no', { status: 401, statusText: 'Unauthorized' });
      expect(error()?.status).toBe(401); // la pantalla igual recibe el error
    }

    expect(sesion.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 401 cuando la sesión ya terminó no hace nada: ni aviso ni navegación', () => {
    sesion.iniciar(respuestaLogin());
    const { error } = pedir('/api/creditos');
    const peticion = backend.expectOne('/api/creditos');

    // La sesión termina (por ejemplo, el usuario salió) mientras la petición sigue en vuelo.
    sesion.cerrar();
    peticion.flush(
      { codigo: 'NO_AUTENTICADO', mensaje: 'Debe ingresar.' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(error()?.codigo).toBe('NO_AUTENTICADO');
    expect(sesion.isAuthenticated()).toBe(false);
    expect(router.navigate).not.toHaveBeenCalled();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 401 sin ninguna sesión abierta tampoco avisa ni navega', () => {
    const { error } = pedir('/api/creditos');
    backend
      .expectOne('/api/creditos')
      .flush({ codigo: 'NO_AUTENTICADO', mensaje: 'x' }, { status: 401, statusText: 'x' });

    expect(error()?.status).toBe(401);
    expect(router.navigate).not.toHaveBeenCalled();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 401 CREDENCIALES_INVALIDAS del login no cierra nada: se queda en el formulario', () => {
    sesion.iniciar(respuestaLogin());
    const { error } = pedir('/api/auth/login', 'post');
    backend
      .expectOne('/api/auth/login')
      .flush(
        { codigo: 'CREDENCIALES_INVALIDAS', mensaje: 'Usuario o clave incorrectos.' },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(error()?.codigo).toBe('CREDENCIALES_INVALIDAS');
    expect(sesion.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 500 ERROR_INTERNO muestra el aviso genérico', () => {
    const { error } = pedir('/api/creditos');
    backend
      .expectOne('/api/creditos')
      .flush(
        { codigo: 'ERROR_INTERNO', mensaje: 'Error interno.' },
        { status: 500, statusText: 'Server Error' },
      );
    expect(error()?.status).toBe(500);
    expect(sonner.error).toHaveBeenCalledWith(
      'Ocurrió un error inesperado. Intente de nuevo más tarde.',
    );
  });

  it.each([502, 503, 504, 500, 599])(
    'un %s sin el cuerpo estándar (proxy con el servicio caído) es SIN_CONEXION y no muestra aviso',
    (status) => {
      const { error } = pedir('/api/creditos');
      backend
        .expectOne('/api/creditos')
        .flush('<html>Bad Gateway</html>', { status, statusText: 'x' });
      expect(error()).toMatchObject({
        status,
        codigo: 'SIN_CONEXION',
        mensaje: MENSAJE_SIN_CONEXION,
      });
      expect(sonner.error).not.toHaveBeenCalled();
    },
  );

  it('un 503 con cuerpo estándar sigue siendo un problema de conexión', () => {
    const { error } = pedir('/api/creditos');
    backend
      .expectOne('/api/creditos')
      .flush({ codigo: 'NO_DISPONIBLE', mensaje: 'x' }, { status: 503, statusText: 'x' });
    expect(error()?.codigo).toBe('SIN_CONEXION');
  });

  it('un 503 PASARELA_NO_DISPONIBLE conserva su código y su mensaje (no es un problema de conexión)', () => {
    const { error } = pedir('/api/creditos');
    backend
      .expectOne('/api/creditos')
      .flush(
        { codigo: 'PASARELA_NO_DISPONIBLE', mensaje: 'Openpay no respondió.' },
        { status: 503, statusText: 'x' },
      );
    expect(error()).toMatchObject({
      status: 503,
      codigo: 'PASARELA_NO_DISPONIBLE',
      mensaje: 'Openpay no respondió.',
    });
  });

  it('un 4xx sin el cuerpo estándar recibe el mensaje genérico del estado', () => {
    const { error } = pedir('/api/creditos');
    backend.expectOne('/api/creditos').flush('no', { status: 404, statusText: 'Not Found' });
    expect(error()).toMatchObject({ status: 404, codigo: 'ERROR_DESCONOCIDO' });
  });

  it('un Retry-After que no es un entero válido se ignora', () => {
    const { error } = pedir('/api/simulaciones');
    backend.expectOne('/api/simulaciones').flush(
      { codigo: 'LIMITE_EXCEDIDO', mensaje: 'Demasiadas simulaciones.' },
      {
        status: 429,
        statusText: 'x',
        headers: { 'Retry-After': 'Wed, 21 Oct 2026 07:28:00 GMT' },
      },
    );
    expect(error()).toMatchObject({ codigo: 'LIMITE_EXCEDIDO', retryAfterSeconds: null });
  });
});
