import { Routes } from '@angular/router';

import { rolGuard, soloInvitadoGuard } from './core/auth/guards';
import { ROL } from './core/auth/sesion.model';
import { ShellComponent } from './core/layout/containers/shell';

/**
 * Tabla de rutas de la aplicación.
 *
 * Todas las pantallas cuelgan del `ShellComponent`, que elige el layout (público o con barra lateral)
 * y aloja el `<router-outlet>` donde se dibuja cada página.
 *
 * Conceptos para quien viene de React Router:
 *  - `loadComponent` carga la pantalla bajo demanda (code splitting): equivale a `React.lazy`;
 *  - `canActivate` recibe guards: equivale a envolver la ruta en un componente `<RutaProtegida>`;
 *  - `data` son datos estáticos de la ruta; con `withComponentInputBinding()` llegan como `input()`;
 *  - `title` fija el título de la pestaña; `data.miga` alimenta las migas de pan.
 *
 * Roles: CLIENTE usa solicitudes, créditos, tarjetas y notificaciones; ANALISTA usa la bandeja (`/analista`).
 *
 * Una ruta padre sin componente (`solicitudes`, `creditos`) agrupa a sus hijas: aplica el guard una vez
 * y aporta la primera miga de pan; la hija con `path: ''` es la pantalla de la lista.
 */
export const routes: Routes = [
  {
    path: '',
    component: ShellComponent,
    children: [
      {
        path: '',
        title: 'Simulador',
        loadComponent: () =>
          import('./features/simulador/containers/simulador-page').then((m) => m.SimuladorPage),
        data: { miga: 'Simulador' },
      },
      {
        path: 'ingresar',
        title: 'Ingresar',
        canActivate: [soloInvitadoGuard],
        loadComponent: () =>
          import('./features/login/containers/login-page').then((m) => m.LoginPage),
      },
      {
        path: 'solicitudes',
        canActivate: [rolGuard(ROL.CLIENTE)],
        data: { miga: 'Mis solicitudes' },
        children: [
          {
            path: '',
            title: 'Mis solicitudes',
            loadComponent: () =>
              import('./features/solicitudes/containers/solicitudes-page').then(
                (m) => m.SolicitudesPage,
              ),
          },
          {
            path: 'nueva',
            title: 'Nueva solicitud',
            loadComponent: () =>
              import('./features/solicitudes/containers/solicitud-nueva-page').then(
                (m) => m.SolicitudNuevaPage,
              ),
            data: { miga: 'Nueva solicitud' },
          },
        ],
      },
      {
        path: 'creditos',
        canActivate: [rolGuard(ROL.CLIENTE)],
        data: { miga: 'Mis créditos' },
        children: [
          {
            path: '',
            title: 'Mis créditos',
            loadComponent: () =>
              import('./features/creditos/containers/creditos-page').then((m) => m.CreditosPage),
          },
          {
            // A donde Openpay devuelve al cliente después de pagar (carga completa de la página). Va antes de
            // `:id` por claridad; los parámetros de consulta que Openpay agregue no se usan.
            path: 'pagos/:intentoId',
            title: 'Resultado del pago',
            loadComponent: () =>
              import('./features/creditos/containers/pago-retorno-page').then(
                (m) => m.PagoRetornoPage,
              ),
            data: { miga: 'Resultado del pago' },
          },
          {
            path: ':id',
            title: 'Detalle del crédito',
            loadComponent: () =>
              import('./features/creditos/containers/credito-detalle-page').then(
                (m) => m.CreditoDetallePage,
              ),
            data: { miga: 'Detalle del crédito' },
          },
        ],
      },
      {
        path: 'tarjetas',
        title: 'Mis tarjetas',
        canActivate: [rolGuard(ROL.CLIENTE)],
        loadComponent: () =>
          import('./features/tarjetas/containers/tarjetas-page').then((m) => m.TarjetasPage),
        data: { miga: 'Mis tarjetas' },
      },
      {
        path: 'notificaciones',
        title: 'Notificaciones',
        canActivate: [rolGuard(ROL.CLIENTE)],
        loadComponent: () =>
          import('./features/notificaciones/containers/notificaciones-page').then(
            (m) => m.NotificacionesPage,
          ),
        data: { miga: 'Notificaciones' },
      },
      {
        path: 'analista',
        title: 'Bandeja de solicitudes',
        canActivate: [rolGuard(ROL.ANALISTA)],
        loadComponent: () =>
          import('./features/analista/containers/bandeja-page').then((m) => m.BandejaPage),
        data: { miga: 'Bandeja de solicitudes', titulo: 'Bandeja de solicitudes' },
      },
      {
        path: '**',
        title: 'Página no encontrada',
        loadComponent: () =>
          import('./features/pantallas-provisionales/containers/no-encontrada').then(
            (m) => m.NoEncontrada,
          ),
      },
    ],
  },
];
