import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { NgIcon, provideIcons } from '@ng-icons/core';
import {
  lucideBell,
  lucideCalculator,
  lucideChevronsUpDown,
  lucideFileText,
  lucideInbox,
  lucideLandmark,
  lucideLogOut,
} from '@ng-icons/lucide';

import { ZardAvatarComponent } from '@/shared/components/avatar';
import { ZardBreadcrumbImports } from '@/shared/components/breadcrumb';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardDropdownImports } from '@/shared/components/dropdown';
import { ZardSeparatorComponent } from '@/shared/components/separator';
import { ZardSidebarImports } from '@/shared/components/sidebar';
import { MarcaComponent } from '@/shared/ui/marca';

import { DatosUsuario, ItemNavegacion, Miga } from '../models/layout.model';

/**
 * Layout de la zona autenticada: barra lateral con la navegación del rol, barra superior con las
 * migas de pan y el menú del usuario, y el contenido de la página (`<ng-content>`).
 *
 * Es presentacional: recibe todo por `input()` y avisa con `output()`. El `ShellComponent` (contenedor)
 * decide qué menú corresponde al rol y qué hacer al cerrar sesión.
 *
 * Equivalente en React: un `<AppLayout>` con `<Sidebar items>` y `<Outlet/>` de React Router.
 */
@Component({
  selector: 'app-layout-autenticado',
  imports: [
    RouterLink,
    RouterLinkActive,
    NgIcon,
    MarcaComponent,
    ZardAvatarComponent,
    ZardButtonComponent,
    ZardSeparatorComponent,
    ...ZardSidebarImports,
    ...ZardBreadcrumbImports,
    ...ZardDropdownImports,
  ],
  viewProviders: [
    provideIcons({
      lucideBell,
      lucideCalculator,
      lucideChevronsUpDown,
      lucideFileText,
      lucideInbox,
      lucideLandmark,
      lucideLogOut,
    }),
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a
      href="#contenido"
      class="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 focus:z-50 focus:rounded-md focus:bg-card focus:px-3 focus:py-2"
    >
      Ir al contenido
    </a>
    <z-sidebar-provider [zDefaultOpen]="true">
      <z-sidebar>
        <z-sidebar-header class="px-4 py-4">
          <a routerLink="/" aria-label="CrediYa, ir al inicio" class="rounded-md"><app-marca /></a>
        </z-sidebar-header>
        <z-sidebar-content>
          <z-sidebar-group>
            <z-sidebar-group-label>Menú</z-sidebar-group-label>
            <z-sidebar-group-content>
              <ul z-sidebar-menu aria-label="Navegación principal">
                @for (item of navegacion(); track item.ruta) {
                  <li z-sidebar-menu-item>
                    <a
                      z-sidebar-menu-button
                      class="h-10"
                      [routerLink]="item.ruta"
                      routerLinkActive
                      #activo="routerLinkActive"
                      [routerLinkActiveOptions]="{ exact: item.exacto ?? false }"
                      [zActive]="activo.isActive"
                      [zTooltip]="item.etiqueta"
                      [attr.aria-current]="activo.isActive ? 'page' : null"
                    >
                      <ng-icon [name]="item.icono" />
                      <span>{{ item.etiqueta }}</span>
                    </a>
                  </li>
                }
              </ul>
            </z-sidebar-group-content>
          </z-sidebar-group>
        </z-sidebar-content>
      </z-sidebar>

      <z-sidebar-inset>
        <header
          class="sticky top-0 z-10 flex h-14 items-center gap-2 border-b border-border bg-background/95 px-3 backdrop-blur md:px-4"
        >
          <button z-sidebar-trigger aria-label="Mostrar u ocultar el menú lateral"></button>
          <z-separator zOrientation="vertical" class="mx-1 h-5" />
          <z-breadcrumb zLabel="Ruta de navegación" class="min-w-0 flex-1">
            @for (miga of migas(); track miga.etiqueta) {
              <z-breadcrumb-item [routerLink]="miga.ruta ?? '/'">{{
                miga.etiqueta
              }}</z-breadcrumb-item>
            }
          </z-breadcrumb>

          <z-dropdown-menu>
            <button
              dropdown-trigger
              type="button"
              z-button
              zType="ghost"
              class="h-10 gap-2 px-2"
              [attr.aria-label]="'Menú de usuario de ' + usuario().nombre"
            >
              <z-avatar [zFallback]="usuario().iniciales" zAlt="" />
              <span class="hidden text-start leading-tight sm:block">
                <span class="block text-sm font-medium">{{ usuario().nombre }}</span>
                <span class="block text-xs text-muted-foreground">{{ etiquetaRol() }}</span>
              </span>
              <ng-icon name="lucideChevronsUpDown" />
            </button>
            <z-dropdown-menu-label
              >{{ usuario().nombre }} · {{ etiquetaRol() }}</z-dropdown-menu-label
            >
            <z-dropdown-menu-separator />
            <z-dropdown-menu-item (click)="cerrarSesion.emit()">
              <ng-icon name="lucideLogOut" />
              Cerrar sesión
            </z-dropdown-menu-item>
          </z-dropdown-menu>
        </header>

        <main id="contenido" class="mx-auto w-full max-w-6xl flex-1 px-4 py-6 md:px-6 md:py-8">
          <ng-content />
        </main>
      </z-sidebar-inset>
    </z-sidebar-provider>
  `,
})
export class LayoutAutenticadoComponent {
  readonly usuario = input.required<DatosUsuario>();
  readonly navegacion = input.required<readonly ItemNavegacion[]>();
  readonly migas = input<readonly Miga[]>([]);
  /** Se emite cuando el usuario elige "Cerrar sesión" en su menú. */
  readonly cerrarSesion = output<void>();

  protected etiquetaRol(): string {
    return this.usuario().rol === 'ANALISTA' ? 'Analista' : 'Cliente';
  }
}
