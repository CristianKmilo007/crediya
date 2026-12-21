import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  CanActivateFn,
  provideRouter,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';

import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { autenticadoGuard, rolGuard, soloInvitadoGuard } from './guards';
import { returnUrlSeguro } from './rutas-inicio';
import { Rol } from './sesion.model';
import { SessionStore } from './session.store';

describe('guards', () => {
  let sesion: SessionStore;
  let router: Router;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: ZardSonnerService, useValue: { error: vi.fn() } }],
    });
    sesion = TestBed.inject(SessionStore);
    router = TestBed.inject(Router);
  });

  /** Ejecuta un guard funcional como lo haría el router y devuelve `true` o la URL de redirección. */
  function ejecutar(guard: CanActivateFn, url = '/creditos'): boolean | string {
    const valor = TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    );
    return valor instanceof UrlTree ? router.serializeUrl(valor) : (valor as boolean);
  }

  const iniciarComo = (rol: Rol) => sesion.iniciar(respuestaLogin(rol));

  it('autenticadoGuard deja pasar con sesión y, sin ella, redirige al ingreso con returnUrl', () => {
    expect(ejecutar(autenticadoGuard, '/creditos?x=1')).toBe(
      '/ingresar?returnUrl=%2Fcreditos%3Fx%3D1',
    );
    iniciarComo('CLIENTE');
    expect(ejecutar(autenticadoGuard)).toBe(true);
  });

  it('rolGuard sin sesión redirige al ingreso', () => {
    expect(ejecutar(rolGuard('CLIENTE'), '/solicitudes')).toBe(
      '/ingresar?returnUrl=%2Fsolicitudes',
    );
  });

  it('rolGuard sin sesión recuerda la dirección de retorno de Openpay (con sus parámetros) en returnUrl', () => {
    const ruta = '/creditos/pagos/9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f?id=abc123';
    const destino = ejecutar(rolGuard('CLIENTE'), ruta) as string;
    expect(destino).toBe(`/ingresar?returnUrl=${encodeURIComponent(ruta)}`);
    // Lo que guarda el guard es una ruta interna: el login la acepta tal cual.
    const returnUrl = new URL(destino, 'http://localhost').searchParams.get('returnUrl');
    expect(returnUrlSeguro(returnUrl)).toBe(ruta);
  });

  it('rolGuard deja pasar al rol correcto', () => {
    iniciarComo('CLIENTE');
    expect(ejecutar(rolGuard('CLIENTE'))).toBe(true);
  });

  it('rolGuard envía a cada usuario a su inicio cuando el rol no corresponde', () => {
    iniciarComo('ANALISTA');
    expect(ejecutar(rolGuard('CLIENTE'), '/creditos')).toBe('/analista');

    sesion.cerrar();
    iniciarComo('CLIENTE');
    expect(ejecutar(rolGuard('ANALISTA'), '/analista')).toBe('/solicitudes');
  });

  it('soloInvitadoGuard permite el ingreso sin sesión y manda a su inicio a quien ya ingresó', () => {
    expect(ejecutar(soloInvitadoGuard, '/ingresar')).toBe(true);
    iniciarComo('ANALISTA');
    expect(ejecutar(soloInvitadoGuard, '/ingresar')).toBe('/analista');
  });
});
