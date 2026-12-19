import { Rol, ROL } from './sesion.model';

/**
 * Rutas de la aplicación que el control de acceso necesita conocer.
 *
 * Están en un archivo propio (y no dentro de los guards) para que el store, los guards y el login
 * compartan una sola definición sin dependencias circulares.
 */

/** Ruta del formulario de ingreso. */
export const RUTA_LOGIN = '/ingresar';

/** Pantalla donde aterriza cada rol después de ingresar. */
export function rutaInicio(rol: Rol): string {
  return rol === ROL.ANALISTA ? '/analista' : '/solicitudes';
}

/** Rutas que se pueden ver sin sesión: al perder la sesión en ellas no hace falta redirigir. */
export function esRutaPublica(url: string): boolean {
  const ruta = url.split(/[?#]/)[0];
  return ruta === '/' || ruta === RUTA_LOGIN;
}

/**
 * Acepta un `returnUrl` solo si es una ruta interna de la aplicación (empieza por una sola "/").
 * Evita el redireccionamiento abierto: un enlace como `/ingresar?returnUrl=https://sitio-malo.com`
 * no debe sacar al usuario de la aplicación después de ingresar.
 */
export function returnUrlSeguro(returnUrl: string | null | undefined): string | null {
  if (
    !returnUrl ||
    !returnUrl.startsWith('/') ||
    returnUrl.startsWith('//') ||
    returnUrl.startsWith('/\\')
  ) {
    return null;
  }
  return returnUrl;
}
