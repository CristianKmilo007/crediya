import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardButtonComponent } from '@/shared/components/button';
import { MarcaComponent } from '@/shared/ui/marca';

/**
 * Layout para quien no ha ingresado: encabezado con la marca, el enlace al simulador y el botón
 * "Ingresar", y el contenido de la página debajo (`<ng-content>`).
 *
 * Es presentacional: no inyecta servicios. Lo elige el `ShellComponent` cuando no hay sesión.
 */
@Component({
  selector: 'app-layout-publico',
  imports: [RouterLink, ZardButtonComponent, MarcaComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a
      href="#contenido"
      class="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 focus:z-50 focus:rounded-md focus:bg-card focus:px-3 focus:py-2"
    >
      Ir al contenido
    </a>
    <header class="border-b border-border bg-card">
      <div class="mx-auto flex h-16 max-w-6xl items-center justify-between gap-4 px-4 md:px-6">
        <a routerLink="/" aria-label="CrediYa, ir al inicio" class="rounded-md">
          <app-marca />
        </a>
        <nav class="flex items-center gap-1 sm:gap-2" aria-label="Principal">
          <a z-button zType="ghost" routerLink="/" class="h-10 px-3">Simulador</a>
          <a z-button routerLink="/ingresar" class="h-10 px-4">Ingresar</a>
        </nav>
      </div>
    </header>
    <main id="contenido" class="mx-auto w-full max-w-6xl px-4 py-8 md:px-6 md:py-10">
      <ng-content />
    </main>
  `,
})
export class LayoutPublicoComponent {}
