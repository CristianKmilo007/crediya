import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Router } from '@angular/router';

import { routes } from '@/app.routes';
import { SessionStore } from '@/core/auth/session.store';
import { ZardSonnerService } from '@/shared/components/sonner';
import { respuestaLogin } from '@/testing/pruebas';

import { construirMigas } from './migas';

/** Crea un snapshot mínimo: solo lo que `construirMigas` lee (url, configuración de la ruta, firstChild). */
function ruta(
  paths: string[],
  data: Record<string, unknown>,
  hijo: ActivatedRouteSnapshot | null = null,
) {
  return {
    url: paths.map((path) => ({ path })),
    data,
    routeConfig: { data },
    firstChild: hijo,
  } as unknown as ActivatedRouteSnapshot;
}

describe('construirMigas', () => {
  it('acumula la URL de cada tramo y deja la pantalla actual sin enlace', () => {
    const detalle = ruta(
      [':id'].map(() => '7'),
      { miga: 'Detalle del crédito' },
    );
    const creditos = ruta(['creditos'], { miga: 'Mis créditos' }, detalle);
    const raiz = ruta([], {}, ruta([], {}, creditos));

    expect(construirMigas(raiz)).toEqual([
      { etiqueta: 'Mis créditos', ruta: '/creditos' },
      { etiqueta: 'Detalle del crédito', ruta: null },
    ]);
  });

  it('una ruta sin miga no aporta tramo', () => {
    expect(construirMigas(ruta([], {}, ruta(['ingresar'], {})))).toEqual([]);
  });

  // Regresión: el router copia el `data` de una ruta sin componente a su hija con `path: ''`.
  describe('con el router real y las rutas reales', () => {
    async function migasDe(url: string): Promise<string[]> {
      TestBed.configureTestingModule({
        providers: [
          provideRouter(routes),
          { provide: ZardSonnerService, useValue: { error: vi.fn() } },
        ],
      });
      sessionStorage.clear();
      TestBed.inject(SessionStore).iniciar(respuestaLogin('CLIENTE'));
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      return construirMigas(router.routerState.snapshot.root).map((m) => m.etiqueta);
    }

    it('/creditos muestra "Mis créditos" una sola vez', async () => {
      expect(await migasDe('/creditos')).toEqual(['Mis créditos']);
    });

    it('/creditos/7 muestra Mis créditos y el detalle', async () => {
      expect(await migasDe('/creditos/7')).toEqual(['Mis créditos', 'Detalle del crédito']);
    });
  });
});
