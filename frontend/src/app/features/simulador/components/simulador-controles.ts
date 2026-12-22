import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { ZardInputComponent } from '@/shared/components/input';
import { ZardInputGroupImports } from '@/shared/components/input-group';
import { ZardSliderComponent } from '@/shared/components/slider';
import { formatearDinero } from '@/shared/ui/dinero.pipe';
import { aNumero, aTexto, NumeroConMilesDirective } from '@/shared/ui/numero-con-miles.directive';

import { montoValido, RANGO_MONTO, RANGO_PLAZO } from '../models/simulacion.model';

/**
 * Controles del simulador (presentacional): monto con deslizador y campo numérico, y plazo con deslizador.
 *
 * Recibe los valores actuales por `input()` y avisa los cambios por `output()`; no calcula nada ni
 * llama a la API (eso lo hace el contenedor). Equivalente en React: un componente controlado
 * (`value` + `onChange`).
 *
 * El campo numérico no deja escribir letras ni signos (`appNumeroConMiles`) y solo emite valores dentro del
 * rango. Mientras el monto escrito no sea válido muestra el motivo y no cambia el monto, así no se envían
 * peticiones que la API rechazaría.
 */
@Component({
  selector: 'app-simulador-controles',
  imports: [
    NumeroConMilesDirective,
    ZardInputComponent,
    ZardSliderComponent,
    ...ZardInputGroupImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex flex-col gap-8">
      <div class="flex flex-col gap-3">
        <label for="simulador-monto" class="text-sm font-medium">¿Cuánto necesita?</label>
        <z-input-group class="h-11">
          <z-input-group-addon>
            <span z-input-group-text aria-hidden="true">$</span>
          </z-input-group-addon>
          <input
            z-input
            appNumeroConMiles
            id="simulador-monto"
            type="text"
            inputmode="numeric"
            class="cifras h-full text-lg md:text-lg"
            [value]="montoTexto()"
            [attr.aria-invalid]="errorMonto() ? 'true' : null"
            [attr.aria-describedby]="
              errorMonto() ? 'simulador-monto-error' : 'simulador-monto-ayuda'
            "
            (input)="alEscribirMonto($event)"
          />
        </z-input-group>
        <z-slider
          aria-label="Monto del crédito"
          [zMin]="rangoMonto.min"
          [zMax]="rangoMonto.max"
          [zStep]="rangoMonto.paso"
          [zValue]="[monto()]"
          (zSlideIndexChange)="alMoverMonto($event)"
        />
        @if (errorMonto()) {
          <p id="simulador-monto-error" role="alert" class="text-sm text-destructive">
            {{ errorMonto() }}
          </p>
        } @else {
          <p
            id="simulador-monto-ayuda"
            class="cifras flex justify-between text-sm text-muted-foreground"
          >
            <span>{{ minimoMonto }}</span>
            <span>{{ maximoMonto }}</span>
          </p>
        }
      </div>

      <div class="flex flex-col gap-3">
        <div class="flex items-baseline justify-between">
          <span id="simulador-plazo-etiqueta" class="text-sm font-medium"
            >¿En cuántos meses lo pagará?</span
          >
          <output class="cifras text-lg font-semibold" aria-labelledby="simulador-plazo-etiqueta">
            {{ plazo() }} meses
          </output>
        </div>
        <z-slider
          aria-label="Plazo en meses"
          [zMin]="rangoPlazo.min"
          [zMax]="rangoPlazo.max"
          [zStep]="rangoPlazo.paso"
          [zValue]="[plazo()]"
          (zSlideIndexChange)="alMoverPlazo($event)"
        />
        <p class="cifras flex justify-between text-sm text-muted-foreground">
          <span>{{ rangoPlazo.min }} meses</span>
          <span>{{ rangoPlazo.max }} meses</span>
        </p>
      </div>
    </div>
  `,
})
export class SimuladorControlesComponent {
  readonly monto = input.required<number>();
  readonly plazo = input.required<number>();

  readonly montoCambia = output<number>();
  readonly plazoCambia = output<number>();

  protected readonly rangoMonto = RANGO_MONTO;
  protected readonly rangoPlazo = RANGO_PLAZO;
  protected readonly minimoMonto = formatearDinero(RANGO_MONTO.min);
  protected readonly maximoMonto = formatearDinero(RANGO_MONTO.max);

  /** El monto como se ve en el campo, con puntos de miles. */
  protected readonly montoTexto = computed(() => aTexto(this.monto()));

  /** Mensaje de validación del campo numérico; `null` cuando el texto escrito es válido. */
  protected readonly errorMonto = signal<string | null>(null);

  protected alMoverMonto(valores: number[]): void {
    this.errorMonto.set(null);
    this.montoCambia.emit(valores[0]);
  }

  protected alMoverPlazo(valores: number[]): void {
    this.plazoCambia.emit(valores[0]);
  }

  protected alEscribirMonto(evento: Event): void {
    const valor = aNumero((evento.target as HTMLInputElement).value);
    if (valor !== null && montoValido(valor)) {
      this.errorMonto.set(null);
      this.montoCambia.emit(valor);
    } else {
      this.errorMonto.set(`Ingrese un monto entre ${this.minimoMonto} y ${this.maximoMonto}.`);
    }
  }
}
