import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { ZardButtonComponent } from '@/shared/components/button';
import { CuponComponent } from '@/shared/ui/cupon';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { fechaSolaLarga } from '@/shared/ui/fecha';

import {
  Cuota,
  proximaCuotaPendiente,
  SITUACION_CUOTA,
  situacionDeCuota,
} from '../models/credito.model';
import { CuponCuotaComponent } from './cupon-cuota';

/**
 * El talonario del crédito (presentacional): la pestaña "Cuotas".
 *
 *  - La próxima cuota por pagar es un cupón completo (`app-cupon`): número, fecha de vencimiento, valor,
 *    capital e interés, y en el talón el botón "Pagar cuota". Cartera exige pagar en orden, así que es la
 *    única cuota con acción de pago.
 *  - Las demás cuotas siguen en orden como cupones compactos, en una cuadrícula que se acomoda al ancho: con
 *    60 cuotas sigue siendo legible porque cada cupón es pequeño y la lista crece hacia abajo, sin
 *    desplazamiento horizontal.
 *
 * "Hoy" llega por `input()` (lo calcula el contenedor con un reloj inyectable), así que este componente es una
 * función pura de sus entradas y se prueba con una fecha fija.
 */
@Component({
  selector: 'app-talonario',
  imports: [CuponComponent, CuponCuotaComponent, DineroPipe, ZardButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (proxima(); as siguiente) {
      <app-cupon class="mx-auto max-w-xl" data-testid="cupon-proxima">
        <div cupon-cabecera class="flex flex-wrap items-center justify-between gap-2">
          <h3 class="text-sm font-medium uppercase tracking-wide text-muted-foreground">
            Próxima cuota: {{ siguiente.numero }} de {{ cuotas().length }}
          </h3>
          @if (proximaVencida()) {
            <span class="text-sm font-semibold text-cereza" data-testid="vencida">Vencida</span>
          }
        </div>

        <p
          class="cifras text-4xl font-extrabold text-cafetal sm:text-5xl"
          style="font-stretch: 108%"
        >
          {{ siguiente.valor | dinero }}
        </p>
        <p class="mt-1 text-base">
          Vence el
          <time [attr.datetime]="siguiente.fechaVencimiento">{{ vence() }}</time>
        </p>

        <dl class="mt-5 grid grid-cols-[1fr_auto] gap-x-4 gap-y-2 text-base">
          <dt class="text-muted-foreground">Capital</dt>
          <dd class="cifras text-right font-medium">{{ siguiente.capital | dinero }}</dd>
          <dt class="text-muted-foreground">Interés</dt>
          <dd class="cifras text-right font-medium">{{ siguiente.interes | dinero }}</dd>
        </dl>

        @if (puedePagar()) {
          <div cupon-talon class="flex flex-col gap-2">
            <button
              z-button
              type="button"
              class="h-11 w-full text-base"
              [disabled]="pagoEnCurso()"
              (click)="pagar.emit(siguiente.numero)"
            >
              Pagar cuota
            </button>
            <p class="text-center text-sm text-muted-foreground">
              El pago es simulado: no se piden datos de tarjeta ni de cuenta.
            </p>
          </div>
        }
      </app-cupon>
    }

    @if (otras().length > 0) {
      <h3 class="mb-3 mt-8 text-lg font-semibold">Calendario de cuotas</h3>
      <ul
        class="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3"
        aria-label="Cuotas del crédito"
      >
        @for (cuota of otras(); track cuota.numero) {
          <li class="h-full">
            <app-cupon-cuota
              [cuota]="cuota"
              [situacion]="situacionDe(cuota)"
              [selloNuevo]="cuota.numero === recienPagada()"
            />
          </li>
        }
      </ul>
    }
  `,
})
export class TalonarioComponent {
  readonly cuotas = input.required<readonly Cuota[]>();
  /** El día de hoy en Bogotá como fecha sin hora (`2026-12-18`). */
  readonly hoy = input.required<string>();
  /** `false` en un crédito pagado o cuando no corresponde ofrecer el pago. */
  readonly puedePagar = input(true);
  /** `true` mientras un pago está en curso: el botón queda deshabilitado. */
  readonly pagoEnCurso = input(false);
  /** Número de la cuota que se acaba de pagar en esta sesión (su sello se anima), o `null`. */
  readonly recienPagada = input<number | null>(null);
  /** El cliente pidió pagar la cuota con este número. */
  readonly pagar = output<number>();

  protected readonly proxima = computed(() => proximaCuotaPendiente(this.cuotas()));
  protected readonly proximaVencida = computed(() => {
    const siguiente = this.proxima();
    return (
      siguiente !== null && situacionDeCuota(siguiente, this.hoy()) === SITUACION_CUOTA.VENCIDA
    );
  });
  protected readonly vence = computed(() => fechaSolaLarga(this.proxima()?.fechaVencimiento ?? ''));

  /** Todas las cuotas menos la próxima, en orden de número. */
  protected readonly otras = computed(() => {
    const siguiente = this.proxima();
    return [...this.cuotas()]
      .sort((a, b) => a.numero - b.numero)
      .filter((cuota) => cuota.numero !== siguiente?.numero);
  });

  protected situacionDe(cuota: Cuota) {
    return situacionDeCuota(cuota, this.hoy());
  }
}
