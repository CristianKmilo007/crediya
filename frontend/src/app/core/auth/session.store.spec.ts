import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { ZardSonnerService } from '@/shared/components/sonner';
import { crearJwt, respuestaLogin } from '@/testing/pruebas';

import { leerPayloadJwt, vencimientoDeJwt } from './jwt';
import { CLAVE_SESION, MENSAJE_SESION_EXPIRADA, SessionStore } from './session.store';

describe('jwt', () => {
  it('lee el payload y convierte exp a milisegundos', () => {
    const token = crearJwt({ sub: 'usuario-prueba', nombre: 'Ana Gómez', exp: 1_900_000_000 });
    expect(leerPayloadJwt(token)).toMatchObject({ exp: 1_900_000_000 });
    expect(vencimientoDeJwt(token)).toBe(1_900_000_000_000);
  });

  it('devuelve null con un token mal formado o sin exp', () => {
    expect(leerPayloadJwt('no-es-un-jwt')).toBeNull();
    expect(leerPayloadJwt('a.%%%.c')).toBeNull();
    expect(vencimientoDeJwt(crearJwt({ sub: 'x' }))).toBeNull();
  });
});

describe('SessionStore', () => {
  const sonner = { error: vi.fn() };
  const router = { url: '/', navigate: vi.fn(() => Promise.resolve(true)) };

  function crearStore(): SessionStore {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: ZardSonnerService, useValue: sonner },
        { provide: Router, useValue: router },
      ],
    });
    return TestBed.inject(SessionStore);
  }

  beforeEach(() => {
    sessionStorage.clear();
    sonner.error.mockClear();
    router.navigate.mockClear();
    router.url = '/';
    vi.useFakeTimers();
  });

  afterEach(() => vi.useRealTimers());

  it('abre la sesión con el vencimiento leído del token y expone usuario, rol e iniciales', () => {
    const store = crearStore();
    const respuesta = respuestaLogin('CLIENTE', 600);
    const sesion = store.iniciar(respuesta);

    expect(store.isAuthenticated()).toBe(true);
    expect(store.rol()).toBe('CLIENTE');
    expect(store.clienteId()).toBe('CLI-001');
    expect(store.nombre()).toBe('Ana Gómez');
    expect(store.iniciales()).toBe('AG');
    expect(sesion.expiraEn).toBe(vencimientoDeJwt(respuesta.token));
  });

  it('rechaza un token sin vencimiento', () => {
    const store = crearStore();
    expect(() => store.iniciar({ ...respuestaLogin(), token: crearJwt({ sub: 'x' }) })).toThrow();
    expect(store.isAuthenticated()).toBe(false);
  });

  it('persiste en sessionStorage y la recupera al crear otro store (recarga de la página)', () => {
    crearStore().iniciar(respuestaLogin('ANALISTA'));
    expect(sessionStorage.getItem(CLAVE_SESION)).toContain('analista-prueba');

    const recargado = crearStore();
    expect(recargado.isAuthenticated()).toBe(true);
    expect(recargado.rol()).toBe('ANALISTA');
    expect(recargado.clienteId()).toBeNull();
  });

  it('descarta una sesión guardada que ya venció o está corrupta', () => {
    sessionStorage.setItem(
      CLAVE_SESION,
      JSON.stringify({ ...respuestaLogin(), expiraEn: Date.now() - 1000 }),
    );
    expect(crearStore().isAuthenticated()).toBe(false);
    expect(sessionStorage.getItem(CLAVE_SESION)).toBeNull();

    sessionStorage.setItem(CLAVE_SESION, '{no es json');
    expect(crearStore().isAuthenticated()).toBe(false);
  });

  it('cerrar() borra la sesión de memoria y del almacenamiento sin avisos', () => {
    const store = crearStore();
    store.iniciar(respuestaLogin());
    store.cerrar();

    expect(store.isAuthenticated()).toBe(false);
    expect(sessionStorage.getItem(CLAVE_SESION)).toBeNull();
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('termina la sesión cuando pasa exp y avisa con el mensaje de sesión expirada', () => {
    const store = crearStore();
    store.iniciar(respuestaLogin('CLIENTE', 60));

    vi.advanceTimersByTime(59_000);
    expect(store.isAuthenticated()).toBe(true);

    vi.advanceTimersByTime(2_000);
    expect(store.isAuthenticated()).toBe(false);
    expect(sonner.error).toHaveBeenCalledWith(MENSAJE_SESION_EXPIRADA);
    expect(MENSAJE_SESION_EXPIRADA).toBe('Su sesión expiró. Ingrese de nuevo.');
  });

  it('al expirar en una pantalla protegida lleva al ingreso con returnUrl; en una pública no redirige', () => {
    const store = crearStore();
    store.iniciar(respuestaLogin());
    router.url = '/creditos/7';
    store.expirar();
    expect(router.navigate).toHaveBeenCalledWith(['/ingresar'], {
      queryParams: { returnUrl: '/creditos/7' },
    });

    router.navigate.mockClear();
    store.iniciar(respuestaLogin());
    router.url = '/';
    store.expirar();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('expirar() actúa una sola vez aunque lo llamen varias peticiones con 401 a la vez', () => {
    const store = crearStore();
    store.iniciar(respuestaLogin());
    router.url = '/solicitudes';

    store.expirar();
    store.expirar();

    expect(sonner.error).toHaveBeenCalledTimes(1);
    expect(router.navigate).toHaveBeenCalledTimes(1);
  });

  it('expirar() sin sesión no avisa ni navega', () => {
    const store = crearStore();
    router.url = '/solicitudes';
    store.expirar();
    expect(sonner.error).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('iniciar dos veces cancela el temporizador de la primera sesión', () => {
    const store = crearStore();
    store.iniciar(respuestaLogin('CLIENTE', 60));
    store.iniciar(respuestaLogin('CLIENTE', 3600)); // reemplaza la sesión y su temporizador

    vi.advanceTimersByTime(61_000); // pasó el vencimiento de la primera, no el de la segunda
    expect(store.isAuthenticated()).toBe(true);
    expect(sonner.error).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(1);
  });
});
