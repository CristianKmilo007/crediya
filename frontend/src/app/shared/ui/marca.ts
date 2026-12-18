import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Marca de la aplicación: el nombre "CrediYa" en Archivo, con "Ya" en el verde de la marca y un punto dorado.
 * Componente presentacional sin entradas: se usa en el encabezado público y en la barra lateral.
 */
@Component({
  selector: 'app-marca',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span
      class="font-display text-xl font-extrabold tracking-tight text-tinta"
      style="font-stretch: 112%"
    >
      Credi<span class="text-cafetal">Ya</span><span class="text-oro" aria-hidden="true">.</span>
    </span>
  `,
})
export class MarcaComponent {}
