import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardButtonComponent } from '@/shared/components/button';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

/** Pantalla para cualquier ruta que no existe (la ruta comodín `**` del router). */
@Component({
  selector: 'app-no-encontrada',
  imports: [RouterLink, ZardButtonComponent, EncabezadoPaginaComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="No encontramos esta página"
      descripcion="La dirección no existe o cambió de lugar. Vuelva al simulador para continuar."
    >
      <a z-button routerLink="/" class="h-10">Ir al simulador</a>
    </app-encabezado-pagina>
  `,
})
export class NoEncontrada {}
