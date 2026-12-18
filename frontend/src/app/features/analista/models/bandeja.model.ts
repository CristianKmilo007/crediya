import { Solicitud } from '@/features/solicitudes/models/solicitud.model';
import { ESTADO_SOLICITUD, EstadoSolicitud } from '@/shared/ui/estado-solicitud-badge';
import { analizarInstante } from '@/shared/ui/fecha';

/**
 * Modelos y reglas puras de la bandeja del analista (`/analista`). Las solicitudes tienen la misma forma que
 * en el área del cliente (`SolicitudResponse` del servicio solicitudes), por eso se reutiliza `Solicitud`.
 */

/** Códigos de error del servicio solicitudes que la bandeja distingue. */
export const CODIGO_CAPACIDAD_INSUFICIENTE = 'CAPACIDAD_DE_PAGO_INSUFICIENTE';
export const CODIGO_ESTADO_INVALIDO = 'ESTADO_INVALIDO';
export const CODIGO_CONFLICTO_CONCURRENCIA = 'CONFLICTO_CONCURRENCIA';
export const CODIGO_DATOS_INVALIDOS = 'DATOS_INVALIDOS';

/** Un motivo de rechazo admite hasta 500 caracteres (`@Size(max = 500)` en `RechazoRequest`). */
export const MOTIVO_MAXIMO = 500;

/** Qué solicitudes muestra la bandeja: las del estado elegido. Por defecto, las pendientes. */
export type FiltroBandeja = EstadoSolicitud;
export const FILTRO_INICIAL: FiltroBandeja = ESTADO_SOLICITUD.PENDIENTE;

/** Opciones del selector (toggle-group): el valor es el estado que se envía a `GET /api/solicitudes?estado=`. */
export const OPCIONES_FILTRO: readonly { value: FiltroBandeja; label: string }[] = [
  { value: ESTADO_SOLICITUD.PENDIENTE, label: 'Pendientes' },
  { value: ESTADO_SOLICITUD.APROBADA, label: 'Aprobadas' },
  { value: ESTADO_SOLICITUD.RECHAZADA, label: 'Rechazadas' },
];

/** `true` si el texto es uno de los estados que acepta el filtro (el toggle-group entrega `string`). */
export function esFiltroBandeja(valor: string): valor is FiltroBandeja {
  return OPCIONES_FILTRO.some((opcion) => opcion.value === valor);
}

/** Texto de la bandeja vacía según el filtro. */
export const VACIO_POR_FILTRO: Record<FiltroBandeja, { titulo: string; descripcion: string }> = {
  PENDIENTE: {
    titulo: 'No hay solicitudes pendientes',
    descripcion: 'Cuando un cliente envíe una, aparecerá aquí.',
  },
  APROBADA: {
    titulo: 'No hay solicitudes aprobadas',
    descripcion: 'Las solicitudes que usted apruebe aparecerán aquí.',
  },
  RECHAZADA: {
    titulo: 'No hay solicitudes rechazadas',
    descripcion: 'Las solicitudes que usted rechace aparecerán aquí.',
  },
};

/** Milisegundos de un instante ISO; una fecha ausente o inválida cuenta como "la más antigua". */
function instante(texto: string | null): number {
  const tiempo = texto === null ? NaN : analizarInstante(texto);
  return Number.isNaN(tiempo) ? Number.NEGATIVE_INFINITY : tiempo;
}

/**
 * Ordena la bandeja sin alterar el arreglo recibido:
 *  - pendientes: la más antigua primero, como una fila de espera (la que lleva más tiempo esperando va arriba);
 *  - aprobadas y rechazadas: la resuelta más recientemente primero (si falta `resueltaEn` se usa `creadaEn`).
 * El servicio ya ordena las pendientes por antigüedad, pero la pantalla no depende de eso. El `id` desempata
 * para que el orden sea estable.
 */
export function ordenarBandeja(
  solicitudes: readonly Solicitud[],
  filtro: FiltroBandeja,
): Solicitud[] {
  const pendientes = filtro === ESTADO_SOLICITUD.PENDIENTE;
  return [...solicitudes].sort((a, b) => {
    const diferencia = pendientes
      ? instante(a.creadaEn) - instante(b.creadaEn)
      : instante(b.resueltaEn ?? b.creadaEn) - instante(a.resueltaEn ?? a.creadaEn);
    // `-Infinity - -Infinity` es NaN: dos fechas inválidas se consideran iguales.
    return Number.isNaN(diferencia) || diferencia === 0 ? a.id.localeCompare(b.id) : diferencia;
  });
}

/** Problema de un motivo de rechazo escrito por el analista; `null` si es válido. */
export type ProblemaMotivo = 'vacio' | 'largo';

/**
 * Valida el motivo como lo hace el servicio: obligatorio, no en blanco y de máximo 500 caracteres. El límite
 * se aplica al texto tal como se escribió (el mismo que cuenta el contador de la pantalla); lo que se envía
 * es el texto sin espacios sobrantes en los extremos.
 */
export function validarMotivo(texto: string): ProblemaMotivo | null {
  if (texto.trim().length === 0) {
    return 'vacio';
  }
  return texto.length > MOTIVO_MAXIMO ? 'largo' : null;
}
