import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { ZardAlertDialogImports } from '@/shared/components/alert-dialog';
import { ZardButtonComponent } from '@/shared/components/button';

import { Tarjeta } from '../models/tarjeta.model';

/**
 * Diálogo que confirma borrar una tarjeta (presentacional), con el alert-dialog de Zard: pregunta "¿Borrar la
 * tarjeta terminada en 1234?" y avisa con `confirmar`. Mientras `borrando` es `true` el botón queda ocupado y el
 * diálogo no se puede cerrar. `abierto` es un `model()`: el contenedor lo enlaza con `[abierto]` y `(abiertoChange)`.
 */
@Component({
  selector: 'app-tarjeta-borrar-dialogo',
  imports: [ZardButtonComponent, ...ZardAlertDialogImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-alert-dialog [(zVisible)]="abierto" [zPreventClose]="borrando()">
      <z-alert-dialog-header>
        <z-alert-dialog-title>
          @if (tarjeta()?.terminacion; as fin) {
            ¿Borrar la tarjeta terminada en {{ fin }}?
          } @else {
            ¿Borrar esta tarjeta?
          }
        </z-alert-dialog-title>
        <z-alert-dialog-description>
          Dejará de estar disponible para pagar. Podrá guardarla de nuevo cuando quiera.
        </z-alert-dialog-description>
      </z-alert-dialog-header>

      <z-alert-dialog-footer>
        <button
          type="button"
          z-button
          zType="outline"
          class="h-10"
          z-alert-dialog-close
          [zDisabled]="borrando()"
        >
          Cancelar
        </button>
        <button
          type="button"
          z-button
          zType="destructive"
          class="h-10"
          [zLoading]="borrando()"
          [attr.aria-busy]="borrando()"
          (click)="confirmar.emit()"
        >
          Borrar tarjeta
        </button>
      </z-alert-dialog-footer>
    </z-alert-dialog>
  `,
})
export class TarjetaBorrarDialogoComponent {
  readonly abierto = model(false);
  /** La tarjeta que se borraría; `null` mientras no hay ninguna elegida. */
  readonly tarjeta = input<Tarjeta | null>(null);
  /** `true` mientras la petición está en curso. */
  readonly borrando = input(false);

  /** El cliente confirmó el borrado. */
  readonly confirmar = output<void>();
}
