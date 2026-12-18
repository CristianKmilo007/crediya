import { formatDate } from '@angular/common';

/** Idioma y zona horaria con que se muestran todas las fechas de la aplicación. */
const LOCALE = 'es-CO';
const ZONA_HORARIA = 'America/Bogota';

/**
 * Fecha y hora completas en hora de Colombia: `2026-12-18T14:30:00Z` → `18 de diciembre de 2026, 9:30 a. m.`.
 * Es la que se muestra al pasar el cursor y la que leen los lectores de pantalla.
 *
 * Acepta el instante ISO-8601 que envía la API, con o sin fracciones de segundo. Devuelve `''` si el
 * texto no es una fecha válida.
 */
export function fechaExacta(instante: string): string {
  return formatear(instante, "d 'de' MMMM 'de' y, h:mm a");
}

/** Fecha corta en hora de Colombia, para tablas: `2026-12-18T14:30:00Z` → `18 dic 2026`. */
export function fechaCorta(instante: string): string {
  return formatear(instante, 'd MMM y');
}

function formatear(instante: string, formato: string): string {
  const tiempo = Date.parse(instante);
  return Number.isNaN(tiempo) ? '' : formatDate(tiempo, formato, LOCALE, ZONA_HORARIA);
}

const SEGUNDO = 1_000;
const MINUTO = 60 * SEGUNDO;
const HORA = 60 * MINUTO;
const DIA = 24 * HORA;
/** Pasado este tiempo una fecha relativa deja de ser útil ("hace 45 días") y se muestra la fecha. */
const LIMITE_RELATIVO_DIAS = 30;

/** "hace 1 minuto" / "hace 5 minutos": concuerda el número con la unidad. */
function hace(cantidad: number, singular: string, plural: string): string {
  return `hace ${cantidad} ${cantidad === 1 ? singular : plural}`;
}

/**
 * Fecha relativa en español: "hace unos segundos", "hace 5 minutos", "hace 2 horas", "hace 3 días".
 * Pasados 30 días muestra la fecha corta. No usa `Intl.RelativeTimeFormat` para que el texto no dependa
 * de la versión de ICU del navegador (mismo criterio que el formato de dinero).
 *
 * @param instante instante ISO-8601 del evento
 * @param ahora reloj en milisegundos; se inyecta para poder probar sin esperar
 */
export function fechaRelativa(instante: string, ahora: number = Date.now()): string {
  const tiempo = Date.parse(instante);
  if (Number.isNaN(tiempo)) {
    return '';
  }
  const transcurrido = ahora - tiempo;
  // Un reloj del equipo ligeramente atrasado puede dar un evento "en el futuro": se trata como reciente.
  if (transcurrido < MINUTO) {
    return 'hace unos segundos';
  }
  if (transcurrido < HORA) {
    return hace(Math.floor(transcurrido / MINUTO), 'minuto', 'minutos');
  }
  if (transcurrido < DIA) {
    return hace(Math.floor(transcurrido / HORA), 'hora', 'horas');
  }
  if (transcurrido < LIMITE_RELATIVO_DIAS * DIA) {
    return hace(Math.floor(transcurrido / DIA), 'día', 'días');
  }
  return fechaCorta(instante);
}
