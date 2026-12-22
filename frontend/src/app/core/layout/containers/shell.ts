import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { LoginService } from '../../auth/login.service';
import { ROL } from '../../auth/sesion.model';
import { SessionStore } from '../../auth/session.store';
import { LayoutComponent } from '../components/layout';
import { construirMigas } from '../migas';
import { DatosUsuario, ItemNavegacion } from '../models/layout.model';

const MENU_CLIENTE: readonly ItemNavegacion[] = [
  { etiqueta: 'Simulador', ruta: '/', icono: 'lucideCalculator', exacto: true },
  { etiqueta: 'Mis solicitudes', ruta: '/solicitudes', icono: 'lucideFileText' },
  { etiqueta: 'Mis créditos', ruta: '/creditos', icono: 'lucideLandmark' },
  { etiqueta: 'Mis tarjetas', ruta: '/tarjetas', icono: 'lucideCreditCard' },
  { etiqueta: 'Notificaciones', ruta: '/notificaciones', icono: 'lucideBell' },
];

const MENU_ANALISTA: readonly ItemNavegacion[] = [
  { etiqueta: 'Simulador', ruta: '/', icono: 'lucideCalculator', exacto: true },
  { etiqueta: 'Bandeja de solicitudes', ruta: '/analista', icono: 'lucideInbox' },
];

/**
 * Contenedor raíz de todas las pantallas: le da al layout el usuario (o `null` sin sesión), el menú y
 * las migas. Las páginas (simulador, login...) se muestran dentro del `<router-outlet>`.
 *
 * Por qué un solo `<router-outlet>` fijo: el simulador funciona con y sin sesión, y al iniciar o cerrar
 * sesión solo debe cambiar lo que rodea a la página, nunca la página en sí. Con dos layouts alternados
 * por un `@if` el outlet se recrearía y la ruta activa se activaría de nuevo en el layout equivocado.
 *
 * Es un contenedor: inyecta servicios y posee el estado; el layout es presentacional.
 */
@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, LayoutComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-layout
      [usuario]="datosUsuario()"
      [navegacion]="navegacion()"
      [migas]="migas()"
      (cerrarSesion)="cerrarSesion()"
    >
      <router-outlet />
    </app-layout>
  `,
})
export class ShellComponent {
  protected readonly sesion = inject(SessionStore);
  private readonly login = inject(LoginService);
  private readonly router = inject(Router);

  protected readonly navegacion = computed(() =>
    this.sesion.rol() === ROL.ANALISTA ? MENU_ANALISTA : MENU_CLIENTE,
  );

  protected readonly datosUsuario = computed<DatosUsuario | null>(() => {
    if (!this.sesion.isAuthenticated()) {
      return null;
    }
    const rol = this.sesion.rol();
    const nombre = this.sesion.nombre();
    return rol && nombre ? { nombre, rol, iniciales: this.sesion.iniciales() } : null;
  });

  /** Las migas se recalculan al terminar cada navegación, leyendo el árbol de rutas activo. */
  protected readonly migas = toSignal(
    this.router.events.pipe(
      filter((evento) => evento instanceof NavigationEnd),
      map(() => construirMigas(this.router.routerState.snapshot.root)),
    ),
    { initialValue: [] },
  );

  protected cerrarSesion(): void {
    this.login.salir();
  }
}
