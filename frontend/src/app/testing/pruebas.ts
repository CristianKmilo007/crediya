import { RespuestaLogin, Rol } from '@/core/auth/sesion.model';

/**
 * Utilidades compartidas por las pruebas (no se incluyen en la aplicación: solo las importan archivos `.spec.ts`).
 */

/** Fabrica un JWT con el payload dado. La firma es falsa: el frontend nunca la valida. */
export function crearJwt(payload: Record<string, unknown>): string {
  const base64url = (objeto: unknown) =>
    btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(objeto))))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
  return `${base64url({ alg: 'HS256', typ: 'JWT' })}.${base64url(payload)}.firma`;
}

/** Respuesta de login de ejemplo con un token que vence en `segundos` a partir de ahora. */
export function respuestaLogin(rol: Rol = 'CLIENTE', segundos = 7200): RespuestaLogin {
  const exp = Math.floor(Date.now() / 1000) + segundos;
  return {
    token: crearJwt({
      sub: rol === 'CLIENTE' ? 'usuario-prueba' : 'analista-prueba',
      roles: [rol],
      exp,
    }),
    usuario: rol === 'CLIENTE' ? 'usuario-prueba' : 'analista-prueba',
    nombre: rol === 'CLIENTE' ? 'Ana Gómez' : 'Marta Ríos',
    rol,
    clienteId: rol === 'CLIENTE' ? 'CLI-001' : null,
  };
}
