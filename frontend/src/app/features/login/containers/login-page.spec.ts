import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { authInterceptor } from '@/core/http/auth.interceptor';
import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { LoginPage } from './login-page';

describe('LoginPage', () => {
  const router = {
    url: '/ingresar',
    navigate: vi.fn(() => Promise.resolve(true)),
    navigateByUrl: vi.fn(() => Promise.resolve(true)),
  };
  let fixture: ComponentFixture<LoginPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const campo = (id: string) => raiz().querySelector<HTMLInputElement>(`#${id}`)!;
  const botonVerClave = () =>
    raiz().querySelector<HTMLButtonElement>('button[aria-label$="clave"]')!;

  function escribir(usuario: string, clave: string): void {
    for (const [id, valor] of [
      ['login-usuario', usuario],
      ['login-clave', clave],
    ] as const) {
      campo(id).value = valor;
      campo(id).dispatchEvent(new Event('input'));
    }
  }

  function enviar(): void {
    raiz().querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    sessionStorage.clear();
    router.navigateByUrl.mockClear();
    TestBed.configureTestingModule({
      imports: [LoginPage],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn() } },
        { provide: Router, useValue: router },
      ],
    });
    fixture = TestBed.createComponent(LoginPage);
    backend = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => backend.verify());

  it('no envía nada y muestra los mensajes de validación si los campos están vacíos', () => {
    enviar();
    expect(raiz().textContent).toContain('Ingrese su usuario.');
    expect(raiz().textContent).toContain('Ingrese su clave.');
    backend.expectNone('/api/auth/login');
  });

  it('el botón del ojo muestra y oculta la clave sin enviar el formulario', () => {
    escribir('usuario-prueba', 'clave-prueba');
    expect(campo('login-clave').type).toBe('password');
    expect(botonVerClave().getAttribute('aria-label')).toBe('Mostrar clave');

    botonVerClave().click();
    fixture.detectChanges();
    expect(campo('login-clave').type).toBe('text');
    expect(campo('login-clave').value).toBe('clave-prueba');
    expect(botonVerClave().getAttribute('aria-label')).toBe('Ocultar clave');

    botonVerClave().click();
    fixture.detectChanges();
    expect(campo('login-clave').type).toBe('password');
    backend.expectNone('/api/auth/login');
  });

  it('vuelve a ocultar la clave al enviar', () => {
    escribir('usuario-prueba', 'clave-prueba');
    botonVerClave().click();
    fixture.detectChanges();
    enviar();

    expect(campo('login-clave').type).toBe('password');
    const peticion = backend.expectOne('/api/auth/login');
    expect(peticion.request.body).toEqual({ usuario: 'usuario-prueba', clave: 'clave-prueba' });
    peticion.flush(respuestaLogin('CLIENTE'));
  });

  it('un CLIENTE aterriza en /solicitudes', () => {
    escribir(' usuario-prueba ', 'clave-prueba');
    enviar();

    const peticion = backend.expectOne('/api/auth/login');
    expect(peticion.request.body).toEqual({ usuario: 'usuario-prueba', clave: 'clave-prueba' });
    peticion.flush(respuestaLogin('CLIENTE'));

    expect(router.navigateByUrl).toHaveBeenCalledWith('/solicitudes');
  });

  it('un ANALISTA aterriza en /analista', () => {
    escribir('analista-prueba', 'clave-analista-prueba');
    enviar();
    backend.expectOne('/api/auth/login').flush(respuestaLogin('ANALISTA'));
    expect(router.navigateByUrl).toHaveBeenCalledWith('/analista');
  });

  it('respeta el returnUrl cuando es una ruta interna', () => {
    fixture.componentRef.setInput('returnUrl', '/solicitudes?monto=5000000&plazo=12');
    escribir('usuario-prueba', 'clave-prueba');
    enviar();
    backend.expectOne('/api/auth/login').flush(respuestaLogin('CLIENTE'));
    expect(router.navigateByUrl).toHaveBeenCalledWith('/solicitudes?monto=5000000&plazo=12');
  });

  it('vuelve a la dirección de retorno de Openpay tras ingresar', () => {
    const ruta = '/creditos/pagos/9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f?id=abc123';
    fixture.componentRef.setInput('returnUrl', ruta);
    escribir('usuario-prueba', 'clave-prueba');
    enviar();
    backend.expectOne('/api/auth/login').flush(respuestaLogin('CLIENTE'));
    expect(router.navigateByUrl).toHaveBeenCalledWith(ruta);
  });

  it.each(['//sitio-malo.com/creditos/pagos/1', '/\\sitio-malo.com'])(
    'ignora un returnUrl de otro sitio (%s) y usa el inicio del rol',
    (returnUrl) => {
      fixture.componentRef.setInput('returnUrl', returnUrl);
      escribir('usuario-prueba', 'clave-prueba');
      enviar();
      backend.expectOne('/api/auth/login').flush(respuestaLogin('CLIENTE'));
      expect(router.navigateByUrl).toHaveBeenCalledWith('/solicitudes');
    },
  );

  it('ignora un returnUrl externo y usa el inicio del rol', () => {
    fixture.componentRef.setInput('returnUrl', 'https://sitio-malo.com');
    escribir('usuario-prueba', 'clave-prueba');
    enviar();
    backend.expectOne('/api/auth/login').flush(respuestaLogin('CLIENTE'));
    expect(router.navigateByUrl).toHaveBeenCalledWith('/solicitudes');
  });

  it('muestra en una alerta el mensaje de CREDENCIALES_INVALIDAS y deja volver a intentar', () => {
    escribir('usuario-prueba', 'incorrecta');
    enviar();
    backend
      .expectOne('/api/auth/login')
      .flush(
        { codigo: 'CREDENCIALES_INVALIDAS', mensaje: 'Usuario o clave incorrectos.', detalles: [] },
        { status: 401, statusText: 'Unauthorized' },
      );
    fixture.detectChanges();

    const alerta = raiz().querySelector('z-alert');
    expect(alerta?.textContent).toContain('Usuario o clave incorrectos.');
    expect(alerta?.getAttribute('role')).toBe('alert');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
    expect(raiz().querySelector('button[type=submit]')?.textContent).toContain('Ingresar');
  });

  it('ignora un segundo envío mientras el primero está en curso', () => {
    escribir('usuario-prueba', 'clave-prueba');
    enviar();
    enviar();
    expect(backend.match('/api/auth/login')).toHaveLength(1);
    expect(raiz().querySelector('button[type=submit]')?.getAttribute('aria-busy')).toBe('true');
  });

  it('un error de red también se muestra como mensaje', () => {
    escribir('usuario-prueba', 'clave-prueba');
    enviar();
    backend.expectOne('/api/auth/login').error(new ProgressEvent('error'), { status: 0 });
    fixture.detectChanges();
    expect(raiz().querySelector('z-alert')?.textContent).toContain(
      'No fue posible conectar con el servidor.',
    );
  });
});
