/**
 * Lectura del payload de un JWT sin librerías.
 *
 * Por qué se decodifica en el navegador: solo se necesita `exp` para saber cuándo termina la sesión
 * y avisar al usuario. NO se valida la firma (el navegador no tiene el secreto y no debe tenerlo):
 * la validación real la hacen los servicios en cada petición. Por eso nada de lo que se lee aquí
 * se usa para decidir permisos de seguridad, solo para la experiencia de usuario.
 */

/** Campos del payload que el frontend usa. El token trae además `sub`, `nombre`, `clienteId` y `roles`. */
export interface PayloadJwt {
  /** Vencimiento en segundos desde 1970 (formato estándar de JWT). */
  exp?: number;
}

/**
 * Devuelve el payload del token o `null` si el token no tiene el formato `cabecera.payload.firma`
 * o su payload no es JSON. Nunca lanza: un token ilegible simplemente no da sesión.
 */
export function leerPayloadJwt(token: string): PayloadJwt | null {
  const partes = token.split('.');
  if (partes.length !== 3) {
    return null;
  }
  try {
    // JWT usa base64url (- y _ en lugar de + y /, sin relleno): se normaliza antes de usar atob.
    const base64 = partes[1].replace(/-/g, '+').replace(/_/g, '/');
    const relleno = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const bytes = Uint8Array.from(atob(relleno), (c) => c.charCodeAt(0));
    const json = new TextDecoder().decode(bytes);
    const payload: unknown = JSON.parse(json);
    return typeof payload === 'object' && payload !== null ? (payload as PayloadJwt) : null;
  } catch {
    return null;
  }
}

/** Vencimiento del token en milisegundos desde 1970, o `null` si no trae un `exp` numérico. */
export function vencimientoDeJwt(token: string): number | null {
  const exp = leerPayloadJwt(token)?.exp;
  return typeof exp === 'number' && Number.isFinite(exp) ? exp * 1000 : null;
}
