import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { SessionStore } from '../auth/session.store';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let sesion: SessionStore;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: { error: vi.fn() } },
        { provide: Router, useValue: { url: '/', navigate: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    sesion = TestBed.inject(SessionStore);
  });

  afterEach(() => backend.verify());

  it('agrega Authorization: Bearer a las rutas /api/ del mismo origen cuando hay sesión', () => {
    const { token } = sesion.iniciar(respuestaLogin());
    http.get('/api/creditos').subscribe();
    const peticion = backend.expectOne('/api/creditos');
    expect(peticion.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    peticion.flush([]);
  });

  it('también lo agrega cuando la URL es absoluta pero del mismo origen', () => {
    sesion.iniciar(respuestaLogin());
    const url = `${window.location.origin}/api/notificaciones`;
    http.get(url).subscribe();
    const peticion = backend.expectOne(url);
    expect(peticion.request.headers.has('Authorization')).toBe(true);
    peticion.flush([]);
  });

  it('no lo agrega a la petición de login, aunque haya una sesión previa', () => {
    sesion.iniciar(respuestaLogin());
    http.post('/api/auth/login', {}).subscribe();
    const peticion = backend.expectOne('/api/auth/login');
    expect(peticion.request.headers.has('Authorization')).toBe(false);
    peticion.flush({});
  });

  it('no lo agrega a otros orígenes ni a rutas que no son /api/ (no filtra el token a terceros)', () => {
    sesion.iniciar(respuestaLogin());
    http.get('https://tercero.example.com/api/datos').subscribe();
    http.get('/assets/datos.json').subscribe();
    backend.expectOne('https://tercero.example.com/api/datos').flush({});
    const local = backend.expectOne('/assets/datos.json');
    expect(local.request.headers.has('Authorization')).toBe(false);
    local.flush({});
    expect(backend.match(() => true)).toHaveLength(0);
  });

  it('no agrega nada sin sesión', () => {
    http.get('/api/simulaciones').subscribe();
    const peticion = backend.expectOne('/api/simulaciones');
    expect(peticion.request.headers.has('Authorization')).toBe(false);
    peticion.flush({});
  });
});
