import { InjectionToken } from '@angular/core';

/**
 * Navegación de página completa: sale de la aplicación Angular y le pide al navegador que cargue otra dirección
 * (por ejemplo, la página de pago alojada de Openpay). No es lo mismo que el `Router`, que cambia de pantalla sin
 * recargar la página.
 *
 * Por qué un token y no `window.location.assign` directo: en una prueba, asignar la dirección haría que el
 * navegador abandone la página. Con un token, la aplicación usa el navegador real y una prueba lo reemplaza por un
 * espía (`{ provide: NAVEGADOR, useValue: { irA: vi.fn() } }`) para comprobar a dónde se habría ido.
 *
 * Equivalente en React: pasar `window.location.assign` como dependencia o falsearlo con `vi.spyOn`.
 */
export interface Navegador {
  /** Carga `url` en la pestaña actual (el historial conserva la página de origen). */
  irA(url: string): void;
}

export const NAVEGADOR = new InjectionToken<Navegador>('NAVEGADOR', {
  providedIn: 'root',
  factory: () => ({ irA: (url: string) => window.location.assign(url) }),
});

/**
 * Indica si `url` es una dirección absoluta `https:`. Se exige antes de enviar al cliente a una dirección que
 * entregó el servidor: así una respuesta defectuosa o manipulada no puede llevarlo a `javascript:`, `http:` ni
 * a una ruta relativa de este mismo sitio. También se rechaza una dirección con credenciales incrustadas
 * (`https://usuario@sitio.com/...` o `https://usuario:clave@sitio.com/...`), una forma habitual de disfrazar el
 * verdadero destino de un enlace.
 */
export function esUrlHttps(url: string | null | undefined): url is string {
  if (!url) {
    return false;
  }
  try {
    const direccion = new URL(url);
    return direccion.protocol === 'https:' && !direccion.username && !direccion.password;
  } catch {
    // `new URL` lanza con una dirección relativa o mal formada.
    return false;
  }
}
