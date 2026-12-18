import { ActivatedRouteSnapshot } from '@angular/router';

import { construirMigas } from './migas';

/** Crea un snapshot mínimo: solo lo que `construirMigas` lee (url, data, firstChild). */
function ruta(
  paths: string[],
  data: Record<string, unknown>,
  hijo: ActivatedRouteSnapshot | null = null,
) {
  return {
    url: paths.map((path) => ({ path })),
    data,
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
});
