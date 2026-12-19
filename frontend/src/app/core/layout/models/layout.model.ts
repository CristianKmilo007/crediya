import { Rol } from '../../auth/sesion.model';

/** Entrada del menú lateral. `icono` es el nombre de un icono de Lucide registrado en el layout. */
export interface ItemNavegacion {
  etiqueta: string;
  ruta: string;
  icono: string;
  /** Si es `true` solo se marca activo con la ruta exacta (el Simulador vive en `/`, prefijo de todo). */
  exacto?: boolean;
}

/** Un tramo de las migas de pan. La última (la pantalla actual) no tiene `ruta`: no es un enlace. */
export interface Miga {
  etiqueta: string;
  ruta: string | null;
}

/** Datos del usuario que el menú de usuario necesita mostrar. */
export interface DatosUsuario {
  nombre: string;
  rol: Rol;
  iniciales: string;
}
