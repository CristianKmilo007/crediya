import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardAlertDialogImports } from '@/shared/components/alert-dialog';
import { ZardButtonComponent } from '@/shared/components/button';
import { DineroPipe } from '@/shared/ui/dinero.pipe';

/**
 * Diálogo de confirmación de un pago (presentacional), construido con el alert-dialog de Zard.
 *
 * Un `alert-dialog` interrumpe al usuario para que decida: no se cierra al hacer clic fuera. Aquí pide
 * confirmar "¿Pagar la cuota N?", deja claro el monto y que el pago es simulado, y nunca pide datos de
 * tarjeta ni de cuenta.
 *
 * Estados:
 *  - normal: "Cancelar" y "Pagar cuota";
 *  - `enviando`: el botón de pago queda ocupado y "Cancelar" deshabilitado mientras viaja la petición; además
 *    el diálogo no se puede cerrar de ninguna forma (Escape, clic en el fondo o "Cancelar") gracias a la entrada
 *    local `zPreventClose` del alert-dialog de Zard (ver el README de `shared/components`);
 *  - `error`: tras un fallo de conexión se muestra el mensaje dentro del diálogo y el botón pasa a "Reintentar
 *    pago". El contenedor reenvía la misma llave de idempotencia, de modo que el reintento no duplica el pago.
 *
 * `abierto` es un `model()`: el contenedor lo enlaza con `[(abierto)]` y el diálogo lo pone en `false` al
 * cancelar o al pulsar Escape (equivale a un par `value` / `onChange` en React).
 */
@Component({
  selector: 'app-pago-dialogo',
  imports: [DineroPipe, ZardAlertComponent, ZardButtonComponent, ...ZardAlertDialogImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-alert-dialog [(zVisible)]="abierto" [zPreventClose]="enviando()">
      <z-alert-dialog-header>
        <z-alert-dialog-title>¿Pagar la cuota {{ numero() }}?</z-alert-dialog-title>
        <z-alert-dialog-description>
          Se registrará el pago de
          <strong class="cifras text-foreground">{{ valor() | dinero }}</strong>
          de la cuota {{ numero() }}. Es un pago simulado: no se solicitan datos de tarjeta ni de
          cuenta bancaria.
        </z-alert-dialog-description>
      </z-alert-dialog-header>

      @if (error(); as mensaje) {
        <z-alert
          zType="destructive"
          zRole="alert"
          zTitle="No se pudo registrar el pago"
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
          [disabled]="enviando()"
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
          {{ error() ? 'Reintentar pago' : 'Pagar cuota' }}
        </button>
      </z-alert-dialog-footer>
    </z-alert-dialog>
  `,
})
export class PagoDialogoComponent {
  readonly abierto = model(false);
  readonly numero = input.required<number>();
  readonly valor = input.required<number>();
  /** `true` mientras la petición de pago está en curso. */
  readonly enviando = input(false);
  /** Mensaje de un error de conexión; con él el botón ofrece reintentar. */
  readonly error = input<string | null>(null);

  /** El cliente confirmó el pago (o pidió reintentarlo). */
  readonly confirmar = output<void>();
}
