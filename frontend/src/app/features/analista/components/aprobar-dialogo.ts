import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { Solicitud } from '@/features/solicitudes/models/solicitud.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardAlertDialogImports } from '@/shared/components/alert-dialog';
import { ZardButtonComponent } from '@/shared/components/button';
import { DineroPipe } from '@/shared/ui/dinero.pipe';

/**
 * Diálogo de confirmación de una aprobación (presentacional), construido con el alert-dialog de Zard: pide
 * confirmar "¿Aprobar la solicitud de CLI-001?" y repite el monto, el plazo y la cuota que se aprueban.
 *
 * Estados:
 *  - normal: "Cancelar" y "Aprobar solicitud";
 *  - `enviando`: el botón queda ocupado y el diálogo no se puede cerrar de ninguna forma (Escape, "Cancelar")
 *    gracias a la entrada local `zPreventClose` del alert-dialog de Zard;
 *  - `error`: tras un fallo de conexión el mensaje se muestra dentro del diálogo y el botón pasa a
 *    "Reintentar", porque no se sabe si la aprobación llegó.
 *
 * `abierto` es un `model()`: el contenedor lo enlaza con `[abierto]` y `(abiertoChange)`.
 */
@Component({
  selector: 'app-aprobar-dialogo',
  imports: [DineroPipe, ZardAlertComponent, ZardButtonComponent, ...ZardAlertDialogImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-alert-dialog [(zVisible)]="abierto" [zPreventClose]="enviando()">
      <z-alert-dialog-header>
        <z-alert-dialog-title>¿Aprobar la solicitud de {{ solicitud()?.clienteId }}?</z-alert-dialog-title>
        <z-alert-dialog-description>
          @if (solicitud(); as s) {
            Se aprobará un crédito de
            <strong class="cifras text-foreground">{{ s.monto | dinero }}</strong>
            a {{ s.plazoMeses }} meses, con una cuota mensual de
            <strong class="cifras text-foreground">{{ s.cuotaMensual | dinero }}</strong
            >. El cliente verá su crédito en unos segundos.
          }
        </z-alert-dialog-description>
      </z-alert-dialog-header>

      @if (error(); as mensaje) {
        <z-alert
          zType="destructive"
          zRole="alert"
          zTitle="No se pudo aprobar la solicitud"
          [zDescription]="mensaje"
        />
      }

      <z-alert-dialog-footer>
        <button
          type="button"
          z-button
          zType="outline"
          class="h-10"
          z-alert-dialog-close
          [zDisabled]="enviando()"
        >
          Cancelar
        </button>
        <button
          type="button"
          z-button
          class="h-10"
          [zLoading]="enviando()"
          [attr.aria-busy]="enviando()"
          (click)="confirmar.emit()"
        >
          {{ error() ? 'Reintentar' : 'Aprobar solicitud' }}
        </button>
      </z-alert-dialog-footer>
    </z-alert-dialog>
  `,
})
export class AprobarDialogoComponent {
  readonly abierto = model(false);
  /** La solicitud que se aprobaría; `null` mientras no hay ninguna elegida. */
  readonly solicitud = input<Solicitud | null>(null);
  /** `true` mientras la petición está en curso. */
  readonly enviando = input(false);
  /** Mensaje de un error de conexión; con él el botón ofrece reintentar. */
  readonly error = input<string | null>(null);

  /** El analista confirmó (o reintentó) la aprobación. */
  readonly confirmar = output<void>();
}
