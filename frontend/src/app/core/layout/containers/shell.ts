import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { LoginService } from '../../auth/login.service';
import { ROL } from '../../auth/sesion.model';
import { SessionStore } from '../../auth/session.store';
import { LayoutAutenticadoComponent } from '../components/layout-autenticado';
import { LayoutPublicoComponent } from '../components/layout-publico';
import { construirMigas } from '../migas';
import { DatosUsuario, ItemNavegacion } from '../models/layout.model';

const MENU_CLIENTE: readonly ItemNavegacion[] = [
  { etiqueta: 'Simulador', ruta: '/', icono: 'lucideCalculator', exacto: true },
  { etiqueta: 'Mis solicitudes', ruta: '/solicitudes', icono: 'lucideFileText' },
  { etiqueta: 'Mis créditos', ruta: '/creditos', icono: 'lucideLandmark' },
  { etiqueta: 'Notificaciones', ruta: '/notificaciones', icono: 'lucideBell' },
];

const MENU_ANALISTA: readonly ItemNavegacion[] = [
  { etiqueta: 'Simulador', ruta: '/', icono: 'lucideCalculator', exacto: true },
  { etiqueta: 'Bandeja de solicitudes', ruta: '/analista', icono: 'lucideInbox' },
];

/**
 * Contenedor raíz de todas las pantallas: elige el layout según haya sesión o no y le da el menú y
 * las migas. Las páginas (simulador, login...) se muestran dentro del `<router-outlet>`.
 *
 * Por qué un solo contenedor para ambos layouts: el simulador funciona con y sin sesión, así que la
 * misma ruta `/` debe verse con el layout público o con el autenticado según quién la mire.
 *
 * Es un contenedor: inyecta servicios y posee el estado; los layouts son presentacionales.
 */
@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, LayoutPublicoComponent, LayoutAutenticadoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (sesion.isAuthenticated() && datosUsuario(); as usuario) {
      <app-layout-autenticado
        [usuario]="usuario"
        [navegacion]="navegacion()"
        [migas]="migas()"
        (cerrarSesion)="cerrarSesion()"
      >
        <router-outlet />
      </app-layout-autenticado>
    } @else {
      <app-layout-publico>
        <router-outlet />
      </app-layout-publico>
    }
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
