import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from '@/app.routes';
import { SessionStore } from '@/core/auth/session.store';
import { authInterceptor } from '@/core/http/auth.interceptor';
import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { LayoutComponent } from '../components/layout';

/**
 * Pruebas del shell con el router real y las rutas reales: comprueban el orden de cierre de sesión,
 * el redireccionamiento por 401 y que el cambio de layout no recree la página activa.
 */
describe('ShellComponent', () => {
  const sonner = { error: vi.fn() };
  let backend: HttpTestingController;
  let router: Router;
  let sesion: SessionStore;
  let http: HttpClient;
  let harness: RouterTestingHarness;

  const texto = () => (harness.fixture.nativeElement as HTMLElement).textContent ?? '';
  const hayBarraLateral = () => harness.fixture.nativeElement.querySelector('z-sidebar') !== null;
  const layout = () => harness.fixture.debugElement.query(By.directive(LayoutComponent));

  /** Simula la elección de "Cerrar sesión" en el menú del usuario. */
  function cerrarSesionDesdeElMenu(): void {
    (layout().componentInstance as LayoutComponent).cerrarSesion.emit();
  }

  /** Rutas de la API que se llaman legítimamente sin token (el simulador público y el login). */
  const esPublica = (url: string) =>
    url.startsWith('/api/simulaciones') || url.startsWith('/api/auth/');

  /** Peticiones a rutas no públicas de la API que salieron sin la cabecera `Authorization`. */
  const sinToken = () =>
    backend.match(
      (r) => r.url.startsWith('/api/') && !esPublica(r.url) && !r.headers.has('Authorization'),
    );

  beforeEach(async () => {
    sessionStorage.clear();
    sonner.error.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(withInterceptors([authInterceptor, errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    sesion = TestBed.inject(SessionStore);
    http = TestBed.inject(HttpClient);
    sesion.iniciar(respuestaLogin('CLIENTE'));
    harness = await RouterTestingHarness.create();
  });

  afterEach(() => {
    // Las pantallas con datos piden al abrirse; aquí solo importa lo que se asserta en cada prueba.
    backend.match(() => true);
  });

  it('cerrar sesión desde /solicitudes termina en / con el layout público y sin repetir peticiones privadas', async () => {
    await harness.navigateByUrl('/solicitudes');
    expect(hayBarraLateral()).toBe(true);
    // Con sesión, la pantalla pide su lista una vez y con el token.
    const iniciales = backend.match('/api/solicitudes/mias');
    expect(iniciales).toHaveLength(1);
    expect(iniciales[0].request.headers.get('Authorization')).toMatch(/^Bearer /);
    backend.match(() => true);

    cerrarSesionDesdeElMenu();
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(router.url).toBe('/');
    expect(sesion.isAuthenticated()).toBe(false);
    expect(hayBarraLateral()).toBe(false);
    expect(texto()).toContain('Ingresar');
    // El simulador público sí pide `/api/simulaciones` sin token, y eso es correcto. Lo que no debe pasar
    // es que la pantalla de solicitudes se vuelva a activar y repita su petición sin sesión.
    expect(backend.match('/api/solicitudes/mias')).toHaveLength(0);
    expect(sinToken()).toHaveLength(0);
    expect(sonner.error).not.toHaveBeenCalled();
  });

  it('un 401 en /solicitudes lleva a /ingresar con el returnUrl y deja el layout público', async () => {
    await harness.navigateByUrl('/solicitudes');
    backend.match(() => true);

    http.get('/api/prueba').subscribe({ error: () => undefined });
    backend
      .expectOne('/api/prueba')
      .flush(
        { codigo: 'NO_AUTENTICADO', mensaje: 'Debe ingresar.' },
        { status: 401, statusText: 'x' },
      );
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(router.url).toBe('/ingresar?returnUrl=%2Fsolicitudes');
    expect(hayBarraLateral()).toBe(false);
    expect(sonner.error).toHaveBeenCalledTimes(1);
  });

  it('dos 401 simultáneos producen un solo aviso y una sola navegación', async () => {
    await harness.navigateByUrl('/solicitudes');
    backend.match(() => true);
    const navegar = vi.spyOn(router, 'navigate');

    for (const url of ['/api/prueba-a', '/api/prueba-b']) {
      http.get(url).subscribe({ error: () => undefined });
    }
    for (const peticion of backend.match((r) => r.url.startsWith('/api/prueba'))) {
      peticion.flush(
        { codigo: 'NO_AUTENTICADO', mensaje: 'Debe ingresar.' },
        { status: 401, statusText: 'x' },
      );
    }
    await harness.fixture.whenStable();

    expect(sonner.error).toHaveBeenCalledTimes(1);
    expect(navegar).toHaveBeenCalledTimes(1);
    expect(router.url).toBe('/ingresar?returnUrl=%2Fsolicitudes');
  });

  it('cambiar de layout no recrea la página activa (el simulador conserva su elemento)', async () => {
    await harness.navigateByUrl('/');
    backend.match(() => true);
    const pagina = harness.routeNativeElement;
    expect(hayBarraLateral()).toBe(true);

    sesion.cerrar(); // la ruta `/` es pública: no hay navegación que reemplace la página
    harness.detectChanges();

    expect(hayBarraLateral()).toBe(false);
    expect(harness.routeNativeElement).toBe(pagina);
    expect(pagina?.isConnected).toBe(true);
  });

  describe('Mis tarjetas', () => {
    const enlacesDelMenu = () =>
      [...(harness.fixture.nativeElement as HTMLElement).querySelectorAll('z-sidebar a')].map(
        (a) => [a.textContent?.trim(), a.getAttribute('href')],
      );

    it('el cliente ve "Mis tarjetas" en el menú y su ruta abre la pantalla con su miga', async () => {
      await harness.navigateByUrl('/');
      expect(enlacesDelMenu()).toContainEqual(['Mis tarjetas', '/tarjetas']);

      await harness.navigateByUrl('/tarjetas');
      backend.match(() => true);
      harness.detectChanges();

      expect(router.url).toBe('/tarjetas');
      expect(texto()).toContain('Mis tarjetas');
      expect(
        (harness.fixture.nativeElement as HTMLElement).querySelector('app-tarjetas-page'),
      ).not.toBeNull();
    });

    it('el analista no ve "Mis tarjetas" y /tarjetas lo lleva a su bandeja', async () => {
      sesion.cerrar();
      sesion.iniciar(respuestaLogin('ANALISTA'));
      await harness.navigateByUrl('/tarjetas');
      backend.match(() => true);
      harness.detectChanges();

      expect(router.url).toBe('/analista');
      expect(enlacesDelMenu().map(([etiqueta]) => etiqueta)).not.toContain('Mis tarjetas');
    });
  });

  it('el enlace "Ir al contenido" enfoca el contenido sin cambiar la ruta', async () => {
    await harness.navigateByUrl('/solicitudes');
    const enlace = (harness.fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href="#contenido"]',
    )!;
    const evento = new MouseEvent('click', { bubbles: true, cancelable: true });
    enlace.dispatchEvent(evento);

    expect(evento.defaultPrevented).toBe(true);
    expect(document.activeElement?.id).toBe('contenido');
    expect(router.url).toBe('/solicitudes');
  });
});
