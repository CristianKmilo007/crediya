import { formatDate } from '@angular/common';

/** Idioma con que se muestran todas las fechas de la aplicación. */
const LOCALE = 'es-CO';

/**
 * Zona horaria de todas las fechas: la hora de Colombia (UTC−5).
 *
 * Se escribe como desfase (`-0500`) y no como nombre de zona (`America/Bogota`) porque `formatDate` de
 * Angular solo interpreta desfases y algunas abreviaturas como `UTC`. Un nombre de zona no lo reconoce y,
 * sin error ni aviso, formatea con la zona horaria del equipo: la pantalla mostraría la hora correcta solo
 * en equipos configurados con la hora de Colombia. El desfase fijo es exacto porque Colombia no usa horario
 * de verano.
 */
const ZONA_HORARIA = '-0500';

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

/**
 * Convierte un instante ISO-8601 de la API en milisegundos (`NaN` si no es una fecha).
 *
 * Postgres entrega 6 dígitos de fracción (`...:00.123456Z`) y `Date.parse` solo está especificado para 3:
 * V8 (Chrome, Node) tolera más, pero otros motores pueden devolver `NaN`. Por eso la fracción se normaliza
 * a exactamente 3 dígitos (se trunca, no se redondea, para no cambiar de segundo) antes de interpretarla.
 */
export function analizarInstante(instante: string): number {
  const normalizado = instante.replace(/\.(\d+)/, (_, fraccion: string) => {
    return `.${fraccion.padEnd(3, '0').slice(0, 3)}`;
  });
  return Date.parse(normalizado);
}

function formatear(instante: string, formato: string): string {
  const tiempo = analizarInstante(instante);
  return Number.isNaN(tiempo) ? '' : formatDate(tiempo, formato, LOCALE, ZONA_HORARIA);
}

/** Fecha sin hora tal como la envía la API: `2027-01-18`. */
const FECHA_SOLA = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * Da formato a una fecha sin hora (`2027-01-18`, como `fechaVencimiento`) sin convertirla por UTC.
 *
 * Por qué no `new Date('2027-01-18')`: JavaScript la toma como medianoche UTC, que en Bogotá (UTC−5) es
 * las 7 p. m. del día anterior, y la pantalla mostraría el 17. Aquí el día se arma como un instante UTC
 * del mismo día y se formatea en UTC, de modo que el día calendario nunca cambia.
 */
function formatearFechaSola(fecha: string, formato: string): string {
  const partes = FECHA_SOLA.exec(fecha);
  if (!partes) {
    return '';
  }
  const [anio, mes, dia] = [Number(partes[1]), Number(partes[2]), Number(partes[3])];
  const tiempo = Date.UTC(anio, mes - 1, dia);
  // `Date.UTC` acepta `2027-02-31` y lo desborda a marzo: se rechaza comparando el día de vuelta.
  return new Date(tiempo).getUTCDate() === dia ? formatDate(tiempo, formato, LOCALE, 'UTC') : '';
}

/** Fecha sin hora, corta, para tarjetas y cupones: `2027-01-18` → `18 ene 2027`. */
export function fechaSolaCorta(fecha: string): string {
  return formatearFechaSola(fecha, 'd MMM y');
}

/** Fecha sin hora, completa, para lectores de pantalla y títulos: `2027-01-18` → `18 de enero de 2027`. */
export function fechaSolaLarga(fecha: string): string {
  return formatearFechaSola(fecha, "d 'de' MMMM 'de' y");
}

/**
 * El día de hoy en Bogotá como fecha sin hora (`2026-12-18`), a partir de un reloj en milisegundos.
 * A las 9 p. m. de Bogotá ya es el día siguiente en UTC; por eso "hoy" se calcula en la zona de Colombia.
 * Las fechas ISO se comparan como texto (`'2026-12-17' < '2026-12-18'`) porque su orden alfabético es el cronológico.
 */
export function hoyEnBogota(ahora: number): string {
  return formatDate(ahora, 'yyyy-MM-dd', LOCALE, ZONA_HORARIA);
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
  const tiempo = analizarInstante(instante);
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
