import { registerLocaleData } from '@angular/common';
import localeEsCo from '@angular/common/locales/es-CO';

import { RespuestaLogin, Rol } from '@/core/auth/sesion.model';
import {
  CreditoDetalle,
  CreditoResumen,
  Cuota,
  Movimiento,
} from '@/features/creditos/models/credito.model';
import { Notificacion } from '@/features/notificaciones/models/notificacion.model';
import { Solicitud } from '@/features/solicitudes/models/solicitud.model';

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

/**
 * Solicitud de ejemplo con cifras realistas: 10.000.000 a 24 meses al 24,50 % E.A. (cuota 519.348,94, la que
 * calcula el backend). Cada prueba cambia solo lo que le interesa con `parcial`.
 */
export function solicitudDePrueba(parcial: Partial<Solicitud> = {}): Solicitud {
  return {
    id: '7d6a1c0e-3b52-4a53-9d0f-0a2f6f6a1b11',
    clienteId: 'CLI-001',
    monto: 10_000_000,
    plazoMeses: 24,
    ingresosMensuales: 3_000_000,
    tasaEfectivaAnual: 24.5,
    cuotaMensual: 519_348.94,
    estado: 'PENDIENTE',
    motivoRechazo: null,
    creadaEn: '2026-12-18T14:30:00.123456Z',
    resueltaEn: null,
    ...parcial,
  };
}

/**
 * Crédito de ejemplo para la lista (`GET /api/creditos`): 10.000.000 a 24 meses con 3 cuotas pagadas y la
 * cuota 4 como próxima, que vence el 18 de abril de 2027. `parcial` cambia lo que la prueba necesita.
 */
export function creditoDePrueba(parcial: Partial<CreditoResumen> = {}): CreditoResumen {
  return {
    id: '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01',
    solicitudId: '7d6a1c0e-3b52-4a53-9d0f-0a2f6f6a1b11',
    monto: 10_000_000,
    saldoPendiente: 8_500_000,
    cuotaMensual: 519_348.94,
    plazoMeses: 24,
    cuotasPagadas: 3,
    estado: 'VIGENTE',
    desembolsadoEn: '2026-12-18T14:30:00.123456Z',
    proximaCuota: { numero: 4, fechaVencimiento: '2027-04-18', valor: 519_348.94 },
    ...parcial,
  };
}

/**
 * Calendario de `total` cuotas mensuales que vencen el día 18 desde enero de 2027; las primeras `pagadas`
 * están pagadas. Cada cuota vale 519.348,94 (capital 394.348,94 + interés 125.000,00).
 */
export function cuotasDePrueba(total = 6, pagadas = 0): Cuota[] {
  return Array.from({ length: total }, (_, i) => {
    const anio = 2027 + Math.floor(i / 12);
    const mes = String((i % 12) + 1).padStart(2, '0');
    const fechaVencimiento = `${anio}-${mes}-18`;
    return {
      numero: i + 1,
      fechaVencimiento,
      valor: 519_348.94,
      capital: 394_348.94,
      interes: 125_000,
      estado: i < pagadas ? 'PAGADA' : 'PENDIENTE',
      pagadaEn: i < pagadas ? `${fechaVencimiento}T15:00:00.123456Z` : null,
    };
  });
}

/** Crédito con calendario (`GET /api/creditos/{id}`): 6 cuotas, ninguna pagada, salvo que `parcial` diga otra cosa. */
export function creditoDetalleDePrueba(parcial: Partial<CreditoDetalle> = {}): CreditoDetalle {
  return {
    id: '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01',
    solicitudId: '7d6a1c0e-3b52-4a53-9d0f-0a2f6f6a1b11',
    monto: 10_000_000,
    saldoPendiente: 10_000_000,
    tasaEfectivaAnual: 24.5,
    plazoMeses: 6,
    cuotaMensual: 519_348.94,
    estado: 'VIGENTE',
    desembolsadoEn: '2026-12-18T14:30:00.123456Z',
    cuotas: cuotasDePrueba(6, 0),
    ...parcial,
  };
}

/** Movimiento de ejemplo: un pago de la cuota 1. */
export function movimientoDePrueba(parcial: Partial<Movimiento> = {}): Movimiento {
  return {
    id: 'a3c1f0de-9b1e-4e55-9c3a-1f2b3c4d5e01',
    tipo: 'PAGO',
    valor: 519_348.94,
    saldoDespues: 9_480_651.06,
    numeroCuota: 1,
    ocurridoEn: '2027-01-18T15:00:00.123456Z',
    ...parcial,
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
