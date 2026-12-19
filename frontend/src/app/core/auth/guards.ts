import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { RUTA_LOGIN, rutaInicio } from './rutas-inicio';
import { Rol } from './sesion.model';
import { SessionStore } from './session.store';

/**
 * Guards funcionales: deciden si el router deja entrar a una ruta.
 *
 * Equivalente en React: el componente `<RutaProtegida>` que envuelve las rutas de React Router;
 * en NestJS, un `CanActivate` (`@UseGuards(AuthGuard, RolesGuard)`). Devolver `true` deja pasar;
 * devolver un `UrlTree` redirige sin que la pantalla prohibida llegue a crearse.
 *
 * Importante: estos guards mejoran la experiencia (no mostrar pantallas que fallarían). La seguridad
 * real la imponen los servicios, que validan el token y el rol en cada petición.
 */

/** Exige sesión; si no hay, lleva al ingreso y recuerda la ruta pedida en `returnUrl`. */
export const autenticadoGuard: CanActivateFn = (_route, state) => {
  const sesion = inject(SessionStore);
  const router = inject(Router);
  return sesion.isAuthenticated()
    ? true
    : router.createUrlTree([RUTA_LOGIN], { queryParams: { returnUrl: state.url } });
};

/**
 * Fábrica de guards por rol: `rolGuard(ROL.CLIENTE)`. Sin sesión va al ingreso; con el rol equivocado
 * va a la pantalla de inicio de ese usuario (un analista que escribe `/creditos` termina en `/analista`).
 */
export function rolGuard(rolRequerido: Rol): CanActivateFn {
  return (_route, state) => {
    const sesion = inject(SessionStore);
    const router = inject(Router);
    const rol = sesion.rol();
    if (rol === null) {
      return router.createUrlTree([RUTA_LOGIN], { queryParams: { returnUrl: state.url } });
    }
    return rol === rolRequerido ? true : router.createUrlTree([rutaInicio(rol)]);
  };
}

/** Solo para quien no tiene sesión (la pantalla de ingreso): quien ya ingresó va a su inicio. */
export const soloInvitadoGuard: CanActivateFn = () => {
  const sesion = inject(SessionStore);
  const router = inject(Router);
  const rol = sesion.rol();
  return rol === null ? true : router.createUrlTree([rutaInicio(rol)]);
};
