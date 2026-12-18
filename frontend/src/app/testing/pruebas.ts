import { registerLocaleData } from '@angular/common';
import localeEsCo from '@angular/common/locales/es-CO';

import { RespuestaLogin, Rol } from '@/core/auth/sesion.model';
import { Notificacion } from '@/features/notificaciones/models/notificacion.model';

// La aplicación registra los datos regionales de Colombia en `app.config.ts`; las pruebas de componentes
// no cargan ese archivo, así que se registran aquí (cualquier prueba que importe este módulo los tiene).
registerLocaleData(localeEsCo);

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

/** Notificación de ejemplo; `parcial` cambia los campos que la prueba necesita. */
export function notificacionDePrueba(parcial: Partial<Notificacion> = {}): Notificacion {
  return {
    id: 'c1f1d5de-6a0e-4a3b-8f64-3f4f0b6d2a01',
    tipo: 'SOLICITUD_APROBADA',
    mensaje: 'Su solicitud de $10.000.000,00 fue aprobada.',
    ocurridoEn: '2026-12-18T14:30:00.123456Z',
    ...parcial,
  };
}
