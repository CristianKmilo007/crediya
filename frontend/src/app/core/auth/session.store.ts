import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';

import { ZardSonnerService } from '@/shared/components/sonner';

import { vencimientoDeJwt } from './jwt';
import { esRutaPublica, RUTA_LOGIN } from './rutas-inicio';
import { RespuestaLogin, ROL, Rol, Sesion } from './sesion.model';

/** Clave bajo la que se guarda la sesión en `sessionStorage`. */
export const CLAVE_SESION = 'crediya.sesion';

/** `setTimeout` solo admite hasta 2^31-1 ms; un token de 2 horas queda muy por debajo, pero se protege. */
const MAXIMO_TEMPORIZADOR_MS = 2 ** 31 - 1;

export const MENSAJE_SESION_EXPIRADA = 'Su sesión expiró. Ingrese de nuevo.';

/**
 * Store de la sesión: única fuente de verdad de "quién está conectado".
 *
 * Equivalente en React: un contexto de autenticación (o un store de Zustand) con `useState` para el
 * usuario; las `signal` de Angular cumplen el papel de `useState`/`useMemo`: los `computed` se
 * recalculan solos y las plantillas que los leen se actualizan sin más código.
 *
 * Qué hace:
 *  - guarda la sesión en una signal y la persiste en `sessionStorage` (sobrevive a recargar la
 *    página y se borra al cerrar la pestaña);
 *  - programa un temporizador para terminar la sesión cuando vence el token (`exp`);
 *  - expone el usuario, el rol y `isAuthenticated` para guards, interceptors y plantillas.
 *
 * Compromiso de seguridad (se documenta en el README): `sessionStorage` es legible por cualquier
 * script de la página, así que un XSS podría robar el token. En producción se usaría una cookie
 * httpOnly emitida por un backend-for-frontend; para la demostración se acepta este riesgo.
 */
@Injectable({ providedIn: 'root' })
export class SessionStore {
  private readonly router = inject(Router);
  private readonly sonner = inject(ZardSonnerService);

  private readonly _sesion = signal<Sesion | null>(null);
  private temporizador: ReturnType<typeof setTimeout> | undefined;

  /** Sesión actual de solo lectura (`null` si no hay). */
  readonly sesion = this._sesion.asReadonly();
  readonly isAuthenticated = computed(() => this._sesion() !== null);
  readonly usuario = computed(() => this._sesion()?.usuario ?? null);
  readonly nombre = computed(() => this._sesion()?.nombre ?? null);
  readonly rol = computed<Rol | null>(() => this._sesion()?.rol ?? null);
  readonly clienteId = computed(() => this._sesion()?.clienteId ?? null);
  readonly token = computed(() => this._sesion()?.token ?? null);

  /** Iniciales para el avatar: primera letra de las dos primeras palabras del nombre ("Ana Gómez" → "AG"). */
  readonly iniciales = computed(() => {
    const nombre = this._sesion()?.nombre ?? '';
    return nombre
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((palabra) => palabra[0].toUpperCase())
      .join('');
  });

  constructor() {
    const guardada = this.leerAlmacenada();
    if (guardada) {
      this._sesion.set(guardada);
      this.programarVencimiento(guardada.expiraEn);
    }
    inject(DestroyRef).onDestroy(() => clearTimeout(this.temporizador));
  }

  /**
   * Abre la sesión con la respuesta del login. Lee el vencimiento del propio token; si el token no
   * es un JWT válido con `exp`, se rechaza: una sesión sin vencimiento conocido nunca se cerraría sola.
   */
  iniciar(respuesta: RespuestaLogin): Sesion {
    const expiraEn = vencimientoDeJwt(respuesta.token);
    if (expiraEn === null) {
      throw new Error('El token recibido no es válido.');
    }
    const sesion: Sesion = { ...respuesta, expiraEn };
    this._sesion.set(sesion);
    this.guardar(sesion);
    this.programarVencimiento(expiraEn);
    return sesion;
  }

  /** Cierra la sesión por decisión del usuario: borra todo, sin avisos. */
  cerrar(): void {
    clearTimeout(this.temporizador);
    this.temporizador = undefined;
    this._sesion.set(null);
    try {
      sessionStorage.removeItem(CLAVE_SESION);
    } catch {
      // El almacenamiento no está disponible (modo privado estricto): la sesión en memoria ya se borró.
    }
  }

  /**
   * Cierra la sesión porque el servidor o el reloj dicen que ya no es válida: avisa al usuario y,
   * si estaba en una pantalla que exige sesión, lo lleva al ingreso recordando dónde estaba.
   * Lo llaman el temporizador de vencimiento y el interceptor de errores (401).
   *
   * Solo actúa una vez por sesión: si varias peticiones reciben 401 a la vez, la primera cierra la
   * sesión y las demás encuentran que ya no hay nada que expirar (un solo aviso, una sola navegación).
   * La sesión se borra antes de navegar para que el guard de `/ingresar` (solo invitados) deje pasar.
   */
  expirar(): void {
    if (!this.isAuthenticated()) {
      return;
    }
    this.cerrar();
    this.sonner.error(MENSAJE_SESION_EXPIRADA);
    const urlActual = this.router.url;
    if (!esRutaPublica(urlActual)) {
      void this.router.navigate([RUTA_LOGIN], { queryParams: { returnUrl: urlActual } });
    }
  }

  private programarVencimiento(expiraEn: number): void {
    clearTimeout(this.temporizador);
    const restante = expiraEn - Date.now();
    this.temporizador = setTimeout(
      () => this.expirar(),
      Math.min(Math.max(restante, 0), MAXIMO_TEMPORIZADOR_MS),
    );
  }

  private guardar(sesion: Sesion): void {
    try {
      sessionStorage.setItem(CLAVE_SESION, JSON.stringify(sesion));
    } catch {
      // Sin almacenamiento la sesión vive solo en memoria: se pierde al recargar, pero la app funciona.
    }
  }

  /** Lee y valida la sesión guardada; descarta datos corruptos o vencidos en vez de confiar en ellos. */
  private leerAlmacenada(): Sesion | null {
    try {
      const texto = sessionStorage.getItem(CLAVE_SESION);
      if (!texto) {
        return null;
      }
      const datos: unknown = JSON.parse(texto);
      if (esSesion(datos) && datos.expiraEn > Date.now()) {
        return datos;
      }
      sessionStorage.removeItem(CLAVE_SESION);
    } catch {
      // JSON corrupto o almacenamiento inaccesible: se trata como "sin sesión".
    }
    return null;
  }
}

/** Guarda de tipo: comprueba que lo leído del almacenamiento tiene la forma de una `Sesion`. */
function esSesion(valor: unknown): valor is Sesion {
  if (typeof valor !== 'object' || valor === null) {
    return false;
  }
  const s = valor as Record<string, unknown>;
  return (
    typeof s['token'] === 'string' &&
    typeof s['usuario'] === 'string' &&
    typeof s['nombre'] === 'string' &&
    (s['rol'] === ROL.CLIENTE || s['rol'] === ROL.ANALISTA) &&
    (typeof s['clienteId'] === 'string' || s['clienteId'] === null) &&
    typeof s['expiraEn'] === 'number'
  );
}
