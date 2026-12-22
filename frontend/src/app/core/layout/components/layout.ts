import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { NgIcon, provideIcons } from '@ng-icons/core';
import {
  lucideBell,
  lucideCalculator,
  lucideChevronsUpDown,
  lucideCreditCard,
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
 * Layout único de la aplicación: con `usuario` dibuja la zona autenticada (barra lateral con la
 * navegación del rol y barra superior con migas y menú de usuario); sin `usuario` dibuja la versión
 * pública (encabezado con la marca, el simulador y "Ingresar"). El contenido de la página llega por
 * `<ng-content>` y es el mismo `<router-outlet>` en los dos casos.
 *
 * Por qué un solo layout y no dos: si el contenedor alternara entre dos layouts con un `@if`, el
 * `<router-outlet>` proyectado se destruiría y se volvería a crear al iniciar o cerrar sesión, y la
 * página activa se re-activaría dentro del layout equivocado (al cerrar sesión desde `/solicitudes`
 * volvería a pedir datos sin token). Aquí el outlet nunca se mueve: solo cambia lo que lo rodea.
 *
 * Es presentacional: recibe todo por `input()` y avisa con `output()`. El `ShellComponent` (contenedor)
 * decide qué menú corresponde al rol y qué hacer al cerrar sesión.
 *
 * Equivalente en React: un `<AppLayout>` con `<Outlet/>` de React Router que, según haya usuario,
 * muestra o no la barra lateral alrededor del mismo `<Outlet/>`.
 */
@Component({
  selector: 'app-layout',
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
      lucideCreditCard,
      lucideFileText,
      lucideInbox,
      lucideLandmark,
      lucideLogOut,
    }),
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <!--
      El enlace conserva href="#contenido" (así es un enlace válido y se ve el destino), pero el clic no
      sigue esa dirección: con <base href="/"> se resolvería contra la raíz y el router navegaría a "/".
      El manejador cancela la navegación y mueve el foco al <main> directamente.
    -->
    <a
      href="#contenido"
      class="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 focus:z-50 focus:rounded-md focus:bg-card focus:px-3 focus:py-2"
      (click)="irAlContenido($event, contenido)"
    >
      Ir al contenido
    </a>
    <z-sidebar-provider [zDefaultOpen]="true">
      @if (usuario()) {
        <z-sidebar>
          <z-sidebar-header class="px-4 py-4">
            <a routerLink="/" aria-label="CrediYa, ir al inicio" class="rounded-md"
              ><app-marca
            /></a>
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
      }

      <z-sidebar-inset>
        @if (usuario(); as sesion) {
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
                [attr.aria-label]="'Menú de usuario de ' + sesion.nombre"
              >
                <z-avatar [zFallback]="sesion.iniciales" zAlt="" />
                <span class="hidden text-start leading-tight sm:block">
                  <span class="block text-sm font-medium">{{ sesion.nombre }}</span>
                  <span class="block text-xs text-muted-foreground">{{ etiquetaRol() }}</span>
                </span>
                <ng-icon name="lucideChevronsUpDown" />
              </button>
              <z-dropdown-menu-label
                >{{ sesion.nombre }} · {{ etiquetaRol() }}</z-dropdown-menu-label
              >
              <z-dropdown-menu-separator />
              <z-dropdown-menu-item (click)="cerrarSesion.emit()">
                <ng-icon name="lucideLogOut" />
                Cerrar sesión
              </z-dropdown-menu-item>
            </z-dropdown-menu>
          </header>
        } @else {
          <header class="border-b border-border bg-card">
            <div
              class="mx-auto flex h-16 max-w-6xl items-center justify-between gap-4 px-4 md:px-6"
            >
              <a routerLink="/" aria-label="CrediYa, ir al inicio" class="rounded-md">
                <app-marca />
              </a>
              <nav class="flex items-center gap-1 sm:gap-2" aria-label="Principal">
                <a z-button zType="ghost" routerLink="/" class="h-10 px-3">Simulador</a>
                <a z-button routerLink="/ingresar" class="h-10 px-4">Ingresar</a>
              </nav>
            </div>
          </header>
        }

        <main #contenido id="contenido" tabindex="-1" [class]="clasesContenido()">
          <ng-content />
        </main>
      </z-sidebar-inset>
    </z-sidebar-provider>
  `,
})
export class LayoutComponent {
  /** Datos del usuario conectado; `null` cuando no hay sesión (layout público). */
  readonly usuario = input<DatosUsuario | null>(null);
  readonly navegacion = input<readonly ItemNavegacion[]>([]);
  readonly migas = input<readonly Miga[]>([]);
  /** Se emite cuando el usuario elige "Cerrar sesión" en su menú. */
  readonly cerrarSesion = output<void>();

  protected readonly etiquetaRol = computed(() =>
    this.usuario()?.rol === 'ANALISTA' ? 'Analista' : 'Cliente',
  );

  /** El `<main>` es el mismo elemento en los dos modos; solo cambian sus márgenes verticales. */
  protected readonly clasesContenido = computed(() =>
    this.usuario()
      ? 'mx-auto w-full max-w-6xl flex-1 px-4 py-6 outline-none md:px-6 md:py-8'
      : 'mx-auto w-full max-w-6xl flex-1 px-4 py-8 outline-none md:px-6 md:py-10',
  );

  /** "Ir al contenido": evita la navegación del ancla y deja el foco en el `<main>`. */
  protected irAlContenido(evento: Event, contenido: HTMLElement): void {
    evento.preventDefault();
    contenido.focus();
  }
}
