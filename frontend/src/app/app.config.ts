import { registerLocaleData } from '@angular/common';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import localeEsCo from '@angular/common/locales/es-CO';
import { ApplicationConfig, LOCALE_ID, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, TitleStrategy, withComponentInputBinding } from '@angular/router';

import { authInterceptor } from './core/http/auth.interceptor';
import { errorInterceptor } from './core/http/error.interceptor';
import { TituloPaginaStrategy } from './core/layout/titulo-pagina.strategy';
import { routes } from './app.routes';
import { provideZard } from '@/shared/core/provider/providezard';

// Los datos regionales de Colombia deben registrarse antes de usarlos: Angular no los trae por defecto.
registerLocaleData(localeEsCo);

/**
 * Configuración global de la aplicación (los "providers" raíz).
 *
 * Equivalente en React: el árbol de `<Provider>` de `main.tsx` (router, cliente HTTP, tema...).
 * Equivalente en NestJS: el `AppModule` con sus `providers` e `imports`.
 *
 *  - Sin `provideZoneChangeDetection`: la aplicación es "zoneless" (sin zone.js); Angular actualiza la
 *    vista cuando cambia una signal o un evento de plantilla, no al azar tras cada tarea asíncrona.
 *  - `provideRouter(..., withComponentInputBinding())`: los parámetros de ruta, la query y `data`
 *    llegan a los componentes como `input()`.
 *  - `provideHttpClient(withFetch(), withInterceptors([...]))`: `HttpClient` sobre `fetch`; los
 *    interceptors se ejecutan en orden (primero agrega el token, luego traduce los errores).
 *  - `provideZard()`: registra los plugins de eventos que usan los componentes de Zard UI.
 *  - `LOCALE_ID`: idioma regional para fechas y números de los pipes de Angular (es-CO).
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch(), withInterceptors([authInterceptor, errorInterceptor])),
    provideZard(),
    { provide: LOCALE_ID, useValue: 'es-CO' },
    { provide: TitleStrategy, useExisting: TituloPaginaStrategy },
  ],
};
