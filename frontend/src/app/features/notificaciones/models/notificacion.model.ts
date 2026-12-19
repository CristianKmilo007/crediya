/**
 * Modelos de las notificaciones del cliente. Los nombres de campo coinciden con `NotificacionResponse`
 * del servicio notificaciones (`GET /api/notificaciones`).
 */

/** Tipos de evento que genera una notificación. */
export const TIPO_NOTIFICACION = {
  SOLICITUD_APROBADA: 'SOLICITUD_APROBADA',
  SOLICITUD_RECHAZADA: 'SOLICITUD_RECHAZADA',
  CREDITO_DESEMBOLSADO: 'CREDITO_DESEMBOLSADO',
  PAGO_APLICADO: 'PAGO_APLICADO',
} as const;

export type TipoNotificacion = (typeof TIPO_NOTIFICACION)[keyof typeof TIPO_NOTIFICACION];

/** Una notificación. `mensaje` es texto plano: se muestra siempre como texto, nunca como HTML. */
export interface Notificacion {
  id: string;
  /** Un valor de `TipoNotificacion`; se deja como `string` por si el backend agrega tipos nuevos. */
  tipo: string;
  mensaje: string;
  /** Cuándo ocurrió el evento (no cuándo se procesó); ISO-8601 en UTC, a veces con fracciones de segundo. */
  ocurridoEn: string;
}

/** Cómo se presenta un tipo: nombre de un icono de Lucide (registrado en el componente) y un título corto. */
export interface PresentacionTipo {
  icono: string;
  titulo: string;
}

const PRESENTACION: Record<TipoNotificacion, PresentacionTipo> = {
  SOLICITUD_APROBADA: { icono: 'lucideCircleCheck', titulo: 'Solicitud aprobada' },
  SOLICITUD_RECHAZADA: { icono: 'lucideCircleX', titulo: 'Solicitud rechazada' },
  CREDITO_DESEMBOLSADO: { icono: 'lucideBanknote', titulo: 'Crédito desembolsado' },
  PAGO_APLICADO: { icono: 'lucideReceipt', titulo: 'Pago aplicado' },
};

/** Presentación de un tipo; uno desconocido usa la campana y un título genérico. */
export function presentarTipo(tipo: string): PresentacionTipo {
  return PRESENTACION[tipo as TipoNotificacion] ?? { icono: 'lucideBell', titulo: 'Notificación' };
}
