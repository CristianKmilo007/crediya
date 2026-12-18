import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, NonNullableFormBuilder, ReactiveFormsModule, ValidationErrors } from '@angular/forms';

import { Solicitud } from '@/features/solicitudes/models/solicitud.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardDialogImports } from '@/shared/components/dialog';
import { ZardFieldImports } from '@/shared/components/field';
import { ZardTextareaComponent } from '@/shared/components/textarea';

import { MOTIVO_MAXIMO, validarMotivo } from '../models/bandeja.model';

/** Validador del formulario: el motivo es obligatorio, no puede estar en blanco y tiene un máximo de caracteres. */
function motivoValido(control: AbstractControl<string>): ValidationErrors | null {
  const problema = validarMotivo(control.value ?? '');
  return problema === null ? null : { motivo: problema };
}

/**
 * Diálogo para rechazar una solicitud (presentacional), construido con el dialog de Zard (no el alert-dialog:
 * contiene un formulario) y un textarea de Zard etiquetado "Motivo del rechazo".
 *
 * El motivo es obligatorio, se recorta y no puede quedar en blanco; admite hasta 500 caracteres y un contador
 * en vivo muestra cuántos lleva. Al enviar emite el motivo ya recortado. Un clic fuera del diálogo no lo
 * cierra, para no perder lo escrito por accidente.
 *
 * Estados, igual que el diálogo de aprobación:
 *  - `enviando`: el botón queda ocupado y el diálogo no se puede cerrar (entrada local `zPreventClose`);
 *  - `error`: un fallo de conexión se muestra dentro y el botón pasa a "Reintentar";
 *  - `detalles`: los detalles de un 400 `DATOS_INVALIDOS` que devolvió el servidor.
 *
 * El formulario se vacía cada vez que el diálogo se abre.
 */
@Component({
  selector: 'app-rechazo-dialogo',
  imports: [
    ReactiveFormsModule,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardTextareaComponent,
    ...ZardDialogImports,
    ...ZardFieldImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-dialog [(zVisible)]="abierto" [zPreventClose]="enviando()" [zMaskClosable]="false">
      <form [formGroup]="form" (ngSubmit)="enviar()" novalidate class="flex flex-col gap-4">
        <z-dialog-header>
          <z-dialog-title>Rechazar la solicitud de {{ solicitud()?.clienteId }}</z-dialog-title>
          <z-dialog-description>
            El cliente verá este motivo junto a su solicitud rechazada.
          </z-dialog-description>
        </z-dialog-header>

        @if (error(); as mensaje) {
          <z-alert
            zType="destructive"
            zRole="alert"
            zTitle="No se pudo rechazar la solicitud"
            [zDescription]="mensaje"
          />
        }
        @if (detalles().length > 0) {
          <z-alert
            zType="destructive"
            zRole="alert"
            zTitle="El servidor no aceptó el motivo"
            [zDescription]="detalles().join(' ')"
          />
        }

        <z-field>
          <label z-field-label for="rechazo-motivo">Motivo del rechazo</label>
          <textarea
            z-textarea
            id="rechazo-motivo"
            formControlName="motivo"
            rows="4"
            autocomplete="off"
            (blur)="tocado.set(true)"
            [attr.aria-invalid]="mostrarError()"
            aria-describedby="rechazo-motivo-contador"
            [attr.aria-errormessage]="mostrarError() ? 'rechazo-motivo-error' : null"
          ></textarea>
          <div class="flex items-start justify-between gap-3">
            <div>
              @if (mostrarError()) {
                <z-field-error id="rechazo-motivo-error">{{ mensajeDeError() }}</z-field-error>
              }
            </div>
            <p
              id="rechazo-motivo-contador"
              class="cifras shrink-0 text-sm"
              [class.text-muted-foreground]="!excedido()"
              [class.font-semibold]="excedido()"
              [class.text-cereza]="excedido()"
            >
              {{ longitud() }} / {{ maximo }}
            </p>
          </div>
        </z-field>

        <z-dialog-footer>
          <button
            type="button"
            z-button
            zType="outline"
            class="h-10"
            z-dialog-close
            [zDisabled]="enviando()"
          >
            Cancelar
          </button>
          <button
            type="submit"
            z-button
            zType="destructive"
            class="h-10"
            [zLoading]="enviando()"
            [attr.aria-busy]="enviando()"
          >
            {{ error() ? 'Reintentar' : 'Rechazar solicitud' }}
          </button>
        </z-dialog-footer>
      </form>
    </z-dialog>
  `,
})
export class RechazoDialogoComponent {
  readonly abierto = model(false);
  /** La solicitud que se rechazaría; `null` mientras no hay ninguna elegida. */
  readonly solicitud = input<Solicitud | null>(null);
  /** `true` mientras la petición está en curso. */
  readonly enviando = input(false);
  /** Mensaje de un error de conexión; con él el botón ofrece reintentar. */
  readonly error = input<string | null>(null);
  /** Detalles de un 400 `DATOS_INVALIDOS` del servidor. */
  readonly detalles = input<readonly string[]>([]);

  /** El analista envió el formulario con un motivo válido (ya recortado). */
  readonly rechazar = output<string>();

  protected readonly maximo = MOTIVO_MAXIMO;

  protected readonly form = inject(NonNullableFormBuilder).group({
    motivo: ['', [motivoValido]],
  });

  /** Lo escrito hasta ahora, como señal, para el contador y el mensaje de error en vivo. */
  private readonly texto = toSignal(this.form.controls.motivo.valueChanges, { initialValue: '' });
  protected readonly longitud = computed(() => this.texto().length);
  protected readonly excedido = computed(() => this.texto().length > MOTIVO_MAXIMO);

  /**
   * `true` tras salir del campo o intentar enviar. El error se muestra entonces, o en cuanto el usuario ha
   * escrito algo inválido (por ejemplo, solo espacios o más de 500 caracteres); no antes de tocar el campo.
   */
  protected readonly tocado = signal(false);
  protected readonly mostrarError = computed(
    () => (this.tocado() || this.texto().length > 0) && validarMotivo(this.texto()) !== null,
  );
  protected readonly mensajeDeError = computed(() =>
    validarMotivo(this.texto()) === 'largo'
      ? `El motivo no puede superar ${MOTIVO_MAXIMO} caracteres.`
      : 'Escriba el motivo del rechazo.',
  );

  constructor() {
    // Cada vez que el diálogo se abre empieza vacío (no arrastra el motivo de la solicitud anterior).
    effect(() => {
      if (this.abierto()) {
        untracked(() => {
          this.form.reset();
          this.tocado.set(false);
        });
      }
    });
  }

  protected enviar(): void {
    if (this.enviando()) {
      return;
    }
    this.tocado.set(true);
    if (this.form.invalid) {
      return;
    }
    this.rechazar.emit(this.form.controls.motivo.value.trim());
  }
}
