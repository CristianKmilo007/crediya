import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ReactiveFormsModule } from '@angular/forms';

import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardFieldImports } from '@/shared/components/field';
import { ZardInputComponent } from '@/shared/components/input';
import { ZardInputGroupImports } from '@/shared/components/input-group';
import { formatearDinero } from '@/shared/ui/dinero.pipe';
import { aNumero, NumeroConMilesDirective } from '@/shared/ui/numero-con-miles.directive';
import { RANGO_MONTO, RANGO_PLAZO } from '@/features/simulador/models/simulacion.model';

import { FormularioSolicitud, mensajeDeError } from '../models/solicitud-form';
import { CampoSolicitud, NuevaSolicitud } from '../models/solicitud.model';

/**
 * Campos del formulario de solicitud (presentacional): monto, plazo e ingresos mensuales, con sus mensajes
 * de validación y el botón de envío. Los tres son números enteros: `appNumeroConMiles` no deja escribir letras
 * ni signos y muestra los puntos de miles.
 *
 * El `FormGroup` lo crea y posee el contenedor (así puede leer los valores para calcular la cuota
 * estimada); este componente solo lo dibuja y emite `enviar` con los valores ya válidos. Entre los campos
 * y el botón proyecta contenido (`<ng-content>`): ahí va la cuota estimada.
 *
 * Los errores se muestran después de tocar el campo o de intentar enviar. Si el servidor rechazó un campo
 * (400 `DATOS_INVALIDOS`), su mensaje aparece junto a él hasta que el usuario lo edite.
 */
@Component({
  selector: 'app-solicitud-form',
  imports: [
    ReactiveFormsModule,
    NumeroConMilesDirective,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardInputComponent,
    ...ZardFieldImports,
    ...ZardInputGroupImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form
      [formGroup]="form()"
      (ngSubmit)="enviarFormulario()"
      novalidate
      class="flex flex-col gap-5"
    >
      @if (mensajeError(); as mensaje) {
        <z-alert
          zType="destructive"
          zRole="alert"
          zTitle="No fue posible enviar la solicitud"
          [zDescription]="mensaje"
        />
      }

      <z-field>
        <label z-field-label for="solicitud-monto">Monto que necesita</label>
        <z-input-group class="h-11">
          <z-input-group-addon>
            <span z-input-group-text aria-hidden="true">$</span>
          </z-input-group-addon>
          <input
            z-input
            appNumeroConMiles
            id="solicitud-monto"
            type="text"
            inputmode="numeric"
            class="cifras h-full"
            formControlName="monto"
            [attr.aria-invalid]="error('monto') ? 'true' : null"
            [attr.aria-describedby]="
              error('monto') ? 'solicitud-monto-error' : 'solicitud-monto-ayuda'
            "
          />
        </z-input-group>
        @if (error('monto'); as mensaje) {
          <z-field-error id="solicitud-monto-error">{{ mensaje }}</z-field-error>
        } @else {
          <p z-field-description id="solicitud-monto-ayuda">
            Entre {{ minimoMonto }} y {{ maximoMonto }}.
          </p>
        }
      </z-field>

      <z-field>
        <label z-field-label for="solicitud-plazo">Plazo en meses</label>
        <input
          z-input
          appNumeroConMiles
          id="solicitud-plazo"
          type="text"
          inputmode="numeric"
          class="cifras h-11"
          formControlName="plazoMeses"
          [attr.aria-invalid]="error('plazoMeses') ? 'true' : null"
          [attr.aria-describedby]="
            error('plazoMeses') ? 'solicitud-plazo-error' : 'solicitud-plazo-ayuda'
          "
        />
        @if (error('plazoMeses'); as mensaje) {
          <z-field-error id="solicitud-plazo-error">{{ mensaje }}</z-field-error>
        } @else {
          <p z-field-description id="solicitud-plazo-ayuda">
            Entre {{ rangoPlazo.min }} y {{ rangoPlazo.max }} meses.
          </p>
        }
      </z-field>

      <z-field>
        <label z-field-label for="solicitud-ingresos">Ingresos mensuales</label>
        <z-input-group class="h-11">
          <z-input-group-addon>
            <span z-input-group-text aria-hidden="true">$</span>
          </z-input-group-addon>
          <input
            z-input
            appNumeroConMiles
            id="solicitud-ingresos"
            type="text"
            inputmode="numeric"
            class="cifras h-full"
            formControlName="ingresosMensuales"
            [attr.aria-invalid]="error('ingresosMensuales') ? 'true' : null"
            [attr.aria-describedby]="
              error('ingresosMensuales') ? 'solicitud-ingresos-error' : 'solicitud-ingresos-ayuda'
            "
          />
        </z-input-group>
        @if (error('ingresosMensuales'); as mensaje) {
          <z-field-error id="solicitud-ingresos-error">{{ mensaje }}</z-field-error>
        } @else {
          <p z-field-description id="solicitud-ingresos-ayuda">
            El analista compara su cuota con estos ingresos: la cuota no debe pasar del 30 %.
          </p>
        }
      </z-field>

      <ng-content />

      <button
        z-button
        type="submit"
        class="h-11 text-base"
        [zLoading]="enviando()"
        [attr.aria-busy]="enviando()"
      >
        {{ enviando() ? 'Enviando…' : 'Enviar solicitud' }}
      </button>
    </form>
  `,
})
export class SolicitudFormComponent {
  /** Formulario tipado que crea el contenedor con `crearFormularioSolicitud`. */
  readonly form = input.required<FormularioSolicitud>();
  /** `true` mientras la petición de envío está en curso. */
  readonly enviando = input(false);
  /** Errores que devolvió el servidor para cada campo (400 `DATOS_INVALIDOS`). */
  readonly erroresServidor = input<Partial<Record<CampoSolicitud, string>>>({});
  /** Mensaje general del servidor (422, 500, red caída) para la alerta superior; `null` si no hay. */
  readonly mensajeError = input<string | null>(null);
  /** Valores ya validados, listos para `POST /api/solicitudes`. */
  readonly enviar = output<NuevaSolicitud>();

  protected readonly rangoPlazo = RANGO_PLAZO;
  protected readonly minimoMonto = formatearDinero(RANGO_MONTO.min);
  protected readonly maximoMonto = formatearDinero(RANGO_MONTO.max);

  /** Mensaje de error visible del campo: el de validación local (tras tocarlo) o el que devolvió el servidor. */
  protected error(campo: CampoSolicitud): string | null {
    const control = this.form().controls[campo];
    if (control.invalid && (control.touched || control.dirty)) {
      return mensajeDeError(campo, control);
    }
    return this.erroresServidor()[campo] ?? null;
  }

  protected enviarFormulario(): void {
    if (this.enviando()) {
      return;
    }
    const form = this.form();
    if (form.invalid) {
      form.markAllAsTouched();
      return;
    }
    const valores = form.getRawValue();
    const monto = aNumero(valores.monto);
    const plazoMeses = aNumero(valores.plazoMeses);
    const ingresosMensuales = aNumero(valores.ingresosMensuales);
    if (monto === null || plazoMeses === null || ingresosMensuales === null) {
      return; // No ocurre con el formulario válido; estrecha los tipos sin usar `!`.
    }
    this.enviar.emit({ monto, plazoMeses, ingresosMensuales });
  }
}
