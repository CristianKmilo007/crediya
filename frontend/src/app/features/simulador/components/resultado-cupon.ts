import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Params, RouterLink } from '@angular/router';

import { ZardButtonComponent } from '@/shared/components/button';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { CuponComponent } from '@/shared/ui/cupon';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { TasaPipe } from '@/shared/ui/tasa.pipe';

import { Simulacion, totalIntereses } from '../models/simulacion.model';

/** A dónde lleva el botón "Solicitar este crédito" (depende de quién mira: invitado o cliente). */
export interface AccionSolicitud {
  ruta: string;
  queryParams: Params;
}

/**
 * Resultado de la simulación dentro del cupón (presentacional).
 *
 * Estados:
 *  - sin resultado y cargando → esqueletos (placeholders con la forma del contenido);
 *  - con resultado → el cupón; si se está recalculando se atenúa en vez de desaparecer, para que la
 *    pantalla no parpadee mientras el usuario mueve los deslizadores.
 *
 * `solicitud` es `null` para el analista: el botón no se muestra.
 */
@Component({
  selector: 'app-resultado-cupon',
  imports: [
    CuponComponent,
    DineroPipe,
    TasaPipe,
    RouterLink,
    ZardButtonComponent,
    ZardSkeletonComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-cupon>
      <h2 cupon-cabecera class="text-sm font-medium uppercase tracking-wide text-muted-foreground">
        Su cuota mensual
      </h2>

      @if (simulacion(); as s) {
        <!-- animate.enter corre cuando este div nace, es decir, cuando llega el PRIMER resultado. Los
             recálculos solo cambian el valor de "s": el bloque @if conserva el mismo elemento y no vuelve a
             animarlo (de lo contrario el cupón "saltaría" con cada movimiento de los deslizadores). -->
        <div
          animate.enter="anim-aparece"
          [class.opacity-60]="cargando()"
          class="transition-opacity"
          data-testid="resultado"
          [attr.aria-busy]="cargando()"
        >
          <p
            class="cifras text-4xl font-extrabold text-cafetal sm:text-5xl"
            style="font-stretch: 108%"
          >
            {{ s.cuotaMensual | dinero }}
          </p>
          <p class="mt-1 text-sm text-muted-foreground">durante {{ s.plazoMeses }} meses</p>

          <dl class="mt-6 grid grid-cols-[1fr_auto] gap-x-4 gap-y-3 text-base">
            <dt class="text-muted-foreground">Tasa efectiva anual</dt>
            <dd class="cifras text-right font-medium">{{ s.tasaEfectivaAnual | tasa: 2 }}</dd>
            <dt class="text-muted-foreground">Tasa mensual</dt>
            <dd class="cifras text-right font-medium">{{ s.tasaMensual | tasa: 4 }}</dd>
            <dt class="text-muted-foreground">Total de intereses</dt>
            <dd class="cifras text-right font-medium">{{ intereses() | dinero }}</dd>
            <dt class="border-t border-border pt-3 text-lg font-semibold">Total a pagar</dt>
            <dd class="cifras border-t border-border pt-3 text-right text-lg font-bold">
              {{ s.totalAPagar | dinero }}
            </dd>
          </dl>
        </div>
      } @else {
        <div class="flex flex-col gap-3" aria-hidden="true">
          <z-skeleton class="h-12 w-64 max-w-full" />
          <z-skeleton class="h-4 w-32" />
          <z-skeleton class="mt-4 h-5 w-full" />
          <z-skeleton class="h-5 w-full" />
          <z-skeleton class="h-5 w-full" />
          <z-skeleton class="h-6 w-full" />
        </div>
      }

      @if (solicitud(); as accion) {
        <div cupon-talon class="flex flex-col gap-2">
          <a
            z-button
            class="h-11 w-full text-base"
            [routerLink]="accion.ruta"
            [queryParams]="accion.queryParams"
          >
            Solicitar este crédito
          </a>
          <p class="text-center text-sm text-muted-foreground">
            La aprobación depende de su capacidad de pago.
          </p>
        </div>
      }
    </app-cupon>
  `,
})
export class ResultadoCuponComponent {
  readonly simulacion = input<Simulacion | null>(null);
  /** `true` mientras hay una petición en curso. */
  readonly cargando = input(false);
  readonly solicitud = input<AccionSolicitud | null>(null);

  protected readonly intereses = computed(() => {
    const s = this.simulacion();
    return s ? totalIntereses(s) : 0;
  });
}
