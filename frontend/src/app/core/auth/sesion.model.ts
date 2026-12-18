/**
 * Modelos de la sesión y del login.
 *
 * Equivalente en React/NestJS: son los `type`/DTO que compartirían el cliente y el controlador de
 * autenticación. Los nombres de campo coinciden con el JSON de `POST /api/auth/login` (solicitudes).
 */

/**
 * Roles del sistema. Se usa un objeto constante (y de él se deriva el tipo) para tener un único
 * lugar con los valores: sirve en tiempo de ejecución (guards, menús) y en tiempo de compilación.
 */
export const ROL = {
  CLIENTE: 'CLIENTE',
  ANALISTA: 'ANALISTA',
} as const;

export type Rol = (typeof ROL)[keyof typeof ROL];

/** Cuerpo de la petición de login. */
export interface CredencialesLogin {
  usuario: string;
  clave: string;
}

/** Respuesta del login: el JWT y los datos que la interfaz muestra sin decodificar el token. */
export interface RespuestaLogin {
  token: string;
  usuario: string;
  nombre: string;
  rol: Rol;
  /** Solo los clientes tienen identificador de cliente; el analista recibe `null`. */
  clienteId: string | null;
}

/**
 * Sesión guardada en el navegador: la respuesta del login más la fecha de vencimiento del token
 * (`exp`, en milisegundos desde 1970), leída del propio JWT.
 */
export interface Sesion extends RespuestaLogin {
  expiraEn: number;
}
