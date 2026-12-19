/**
 * Utilidades para decidir si una petición va dirigida a la API propia.
 *
 * Los interceptors las usan para no filtrar el token a terceros: solo las rutas `/api/` del mismo
 * origen que la página (en desarrollo el proxy, en producción nginx) reciben `Authorization`.
 */

/** Ruta (sin dominio ni query) de la petición si es del mismo origen que la página; si no, `null`. */
export function rutaMismoOrigen(url: string): string | null {
  try {
    const destino = new URL(url, window.location.origin);
    return destino.origin === window.location.origin ? destino.pathname : null;
  } catch {
    return null;
  }
}

/** `true` si la petición es del mismo origen y su ruta empieza por `/api/`. */
export function esLlamadaApi(url: string): boolean {
  return rutaMismoOrigen(url)?.startsWith('/api/') ?? false;
}
