import { montoValido, plazoValido } from '@/features/simulador/models/simulacion.model';

/**
 * Modelos de las solicitudes del cliente. Los nombres de campo coinciden con `SolicitudResponse` del
 * servicio solicitudes (`POST /api/solicitudes` y `GET /api/solicitudes/mias`).
 */

/** Una solicitud de crédito. Los montos son pesos con 2 decimales; las fechas, instantes ISO-8601 en UTC. */
export interface Solicitud {
  id: string;
  clienteId: string;
  monto: number;
  plazoMeses: number;
  ingresosMensuales: number;
  tasaEfectivaAnual: number;
  cuotaMensual: number;
  /** `PENDIENTE`, `APROBADA` o `RECHAZADA` (ver `EstadoSolicitud`). */
  estado: string;
  /** Razón escrita por el analista; solo viene en las rechazadas. */
  motivoRechazo: string | null;
  creadaEn: string;
  /** Cuándo la resolvió el analista; `null` mientras está pendiente. */
  resueltaEn: string | null;
}

/** Cuerpo de `POST /api/solicitudes`. */
export interface NuevaSolicitud {
  monto: number;
  plazoMeses: number;
  ingresosMensuales: number;
}

/** Campos del formulario de solicitud (los nombres que usa el backend en sus mensajes de validación). */
export type CampoSolicitud = keyof NuevaSolicitud;

/** La política de crédito aprueba solo si la cuota no pasa del 30 % de los ingresos mensuales. */
export const PORCENTAJE_MAXIMO_CUOTA = 30;

/** Límite que acepta el backend para los ingresos (`@Digits(integer = 13)`). */
export const INGRESOS_MAXIMOS = 9_999_999_999_999;

/**
 * Porcentaje de los ingresos que representa la cuota (`1_500_000` sobre `5_000_000` → `30`).
 * Devuelve `null` si los ingresos no son un valor positivo (no hay con qué comparar).
 */
export function porcentajeDeIngresos(
  cuotaMensual: number,
  ingresosMensuales: number | null,
): number | null {
  if (ingresosMensuales === null || !(ingresosMensuales > 0)) {
    return null;
  }
  return (cuotaMensual / ingresosMensuales) * 100;
}

/**
 * `true` si la cuota supera el 30 % de los ingresos, con la misma comparación estricta del dominio
 * (`cuota <= 30 % de los ingresos` es pagable). Se compara en centavos enteros para que 1.500.000 sobre
 * 5.000.000 no se marque por un error de coma flotante.
 */
export function superaCapacidadDePago(
  cuotaMensual: number,
  ingresosMensuales: number | null,
): boolean {
  if (ingresosMensuales === null || !(ingresosMensuales > 0)) {
    return false;
  }
  const cuota = Math.round(cuotaMensual * 100);
  const ingresos = Math.round(ingresosMensuales * 100);
  return cuota * 100 > ingresos * PORCENTAJE_MAXIMO_CUOTA;
}

/**
 * Lee un valor de la query string (`?monto=5000000`) y lo devuelve como número solo si es un entero
 * que cumple `esValido`; si falta, no es un número o está fuera de rango, devuelve `null` y el campo
 * queda vacío en vez de prellenarse con un valor que la API rechazaría.
 */
export function leerParametroNumerico(
  texto: string | null | undefined,
  esValido: (n: number) => boolean,
): number | null {
  if (texto === null || texto === undefined || texto.trim() === '') {
    return null;
  }
  const valor = Number(texto);
  return esValido(valor) ? valor : null;
}

/** Valores con los que se prellena el formulario desde `?monto=&plazo=` (los inválidos se ignoran). */
export function valoresIniciales(
  monto: string | null | undefined,
  plazo: string | null | undefined,
): { monto: number | null; plazoMeses: number | null } {
  return {
    monto: leerParametroNumerico(monto, montoValido),
    plazoMeses: leerParametroNumerico(plazo, plazoValido),
  };
}

/** Errores del servidor repartidos entre los campos del formulario y los que no pertenecen a ninguno. */
export interface ErroresDeServidor {
  porCampo: Partial<Record<CampoSolicitud, string>>;
  generales: string[];
}

const CAMPOS: readonly CampoSolicitud[] = ['monto', 'plazoMeses', 'ingresosMensuales'];

/**
 * Reparte los `detalles` de un 400 `DATOS_INVALIDOS`. El servicio los envía como `"campo: mensaje"`
 * (p. ej. `"monto: debe ser mayor que cero"`): los que nombran un campo del formulario se muestran junto
 * a él; el resto (un JSON mal formado, por ejemplo) va a la alerta general.
 */
export function repartirDetalles(detalles: readonly string[]): ErroresDeServidor {
  const resultado: ErroresDeServidor = { porCampo: {}, generales: [] };
  for (const detalle of detalles) {
    const separador = detalle.indexOf(':');
    const campo = detalle.slice(0, separador).trim();
    const esCampo = (CAMPOS as readonly string[]).includes(campo);
    if (separador > 0 && esCampo) {
      const clave = campo as CampoSolicitud;
      const mensaje = detalle.slice(separador + 1).trim();
      resultado.porCampo[clave] = [resultado.porCampo[clave], mensaje].filter(Boolean).join(' ');
    } else {
      resultado.generales.push(detalle);
    }
  }
  return resultado;
}
