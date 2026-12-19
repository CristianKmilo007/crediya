import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Encabezado de pantalla: título (el `h1` de la página), descripción opcional y un espacio a la
 * derecha para acciones (botones) mediante proyección de contenido.
 *
 * Uso: `<app-encabezado-pagina titulo="Mis créditos" descripcion="..."><button ...>Acción</button></app-encabezado-pagina>`
 * Equivalente en React: un componente `<PageHeader title description>{children}</PageHeader>`;
 * `<ng-content>` cumple el papel de `children`.
 */
@Component({
  selector: 'app-encabezado-pagina',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div class="max-w-2xl">
        <h1 class="text-2xl font-bold text-tinta md:text-3xl">{{ titulo() }}</h1>
        @if (descripcion()) {
          <p class="mt-1 text-base text-muted-foreground">{{ descripcion() }}</p>
        }
      </div>
      <div class="flex items-center gap-2">
        <ng-content />
      </div>
    </header>
  `,
})
export class EncabezadoPaginaComponent {
  readonly titulo = input.required<string>();
  readonly descripcion = input<string>();
}
