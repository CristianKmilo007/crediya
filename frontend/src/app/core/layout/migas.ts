import { ActivatedRouteSnapshot } from '@angular/router';

import { Miga } from './models/layout.model';

/**
 * Construye las migas de pan recorriendo el árbol de rutas activo.
 *
 * Cada ruta que declara `data: { miga: 'Texto' }` aporta un tramo; el enlace de cada tramo es la
 * URL acumulada hasta esa ruta (`/creditos`, `/creditos/7`). La última miga es la pantalla actual y
 * no lleva enlace. Así las migas se definen junto a la ruta, sin lógica en los componentes.
 *
 * Equivalente en React: el `handle.crumb` de React Router v6.4+ con `useMatches()`.
 */
export function construirMigas(raiz: ActivatedRouteSnapshot): Miga[] {
  const migas: Miga[] = [];
  const segmentos: string[] = [];
  let actual: ActivatedRouteSnapshot | null = raiz;

  while (actual) {
    segmentos.push(...actual.url.map((s) => s.path));
    // Se lee la configuración propia de la ruta y no `actual.data`: con la herencia por defecto del
    // router (`emptyOnly`) una ruta hija con `path: ''` hereda el `data` de su padre sin componente, y
    // la miga del padre (p. ej. "Mis créditos") aparecería dos veces.
    const texto: unknown = actual.routeConfig?.data?.['miga'];
    if (typeof texto === 'string') {
      migas.push({ etiqueta: texto, ruta: '/' + segmentos.join('/') });
    }
    actual = actual.firstChild;
  }

  // La pantalla actual se muestra como texto, no como enlace.
  return migas.map((miga, i) => (i === migas.length - 1 ? { ...miga, ruta: null } : miga));
}
