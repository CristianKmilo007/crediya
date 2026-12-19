import { ChangeDetectionStrategy, Component, input, output, viewChild } from '@angular/core';

import { ZardToggleGroupComponent, ZardToggleGroupItem } from '@/shared/components/toggle-group';

import { esFiltroBandeja, FiltroBandeja, OPCIONES_FILTRO } from '../models/bandeja.model';

/**
 * Selector del estado que muestra la bandeja (presentacional): Pendientes, Aprobadas o Rechazadas, con el
 * toggle-group de Zard en modo de selección única.
 *
 * El toggle-group de Zard permite "apagar" la opción activa al pulsarla otra vez (emite una cadena vacía) y
 * se quedaría sin ninguna marcada. Aquí siempre debe haber un filtro elegido, así que ese caso no se emite
 * hacia arriba: se le devuelve al grupo el valor vigente con `writeValue`. (El simulador resuelve lo mismo
 * en `proyeccion-amortizacion.ts` entregándole un arreglo nuevo en cada cambio; esa vía exige el modo
 * múltiple, por eso aquí se usa `writeValue`.)
 *
 * No sabe de HTTP: recibe el filtro vigente y emite el nuevo cuando el usuario elige otro distinto.
 */
@Component({
  selector: 'app-bandeja-filtro',
  imports: [ZardToggleGroupComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-toggle-group
      zMode="single"
      zType="outline"
      [zSpacing]="0"
      [zItems]="opciones"
      [zValue]="filtro()"
      (valueChange)="alCambiar($event)"
      aria-label="Filtrar las solicitudes por estado"
    />
  `,
})
export class BandejaFiltroComponent {
  /** El filtro vigente. */
  readonly filtro = input.required<FiltroBandeja>();
  /** El usuario eligió un filtro distinto del vigente. */
  readonly cambiar = output<FiltroBandeja>();

  protected readonly opciones: ZardToggleGroupItem[] = OPCIONES_FILTRO.map((opcion) => ({
    ...opcion,
  }));
  private readonly grupo = viewChild.required(ZardToggleGroupComponent);

  protected alCambiar(valor: string | string[]): void {
    const elegido = Array.isArray(valor) ? valor[0] : valor;
    if (elegido && esFiltroBandeja(elegido)) {
      if (elegido !== this.filtro()) {
        this.cambiar.emit(elegido);
      }
      return;
    }
    // Se apagó la opción activa: se vuelve a marcar el filtro vigente.
    this.grupo().writeValue(this.filtro());
  }
}
