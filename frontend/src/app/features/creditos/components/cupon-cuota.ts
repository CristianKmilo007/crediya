import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { fechaCorta, fechaSolaCorta } from '@/shared/ui/fecha';

import { Cuota, SITUACION_CUOTA, SituacionCuota } from '../models/credito.model';

/**
 * Cupón compacto de una cuota del talonario (presentacional). Es la versión pequeña del cupón de la
 * simulación: el mismo borde perforado (dos muescas y una línea punteada dorada), pero en horizontal. A la
 * izquierda del troquel va el número de la cuota; a la derecha, el valor, la fecha y el estado.
 *
 * Tres situaciones (`situacion`):
 *  - `PAGADA`: lleva el sello "Pagada" y la fecha del pago;
 *  - `VENCIDA`: su fecha pasó y no se pagó; se marca "Vencida" en cereza;
 *  - `AL_DIA`: pendiente y aún dentro del plazo; solo muestra la fecha de vencimiento.
 *
 * El sello tiene el elemento estable `.sello-pagada` (atributo `data-sello="pagada"`). Si `selloNuevo` es
 * `true` (la cuota recién pagada) entra con la animación `anim-sello`; en cualquier otro caso aparece quieto.
 *
 * El troquel (la línea punteada) es decorativo y va oculto para los lectores de pantalla; el resto es texto
 * normal: "Cuota 5", el valor, "Vence el ..." y el estado.
 */
@Component({
  selector: 'app-cupon-cuota',
  imports: [DineroPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // `h-full`: el cupón llena su celda de la cuadrícula, así que todos los de una fila miden lo mismo aunque
  // uno lleve la línea "Vencida" o el sello y otro no.
  host: { class: 'block h-full' },
  styles: `
    .cupon-cuota {
      --radio-muesca: 8px;
      --corte: 4.25rem;
      filter: drop-shadow(0 0 0.6px #7f9087) drop-shadow(0 3px 8px rgb(16 35 28 / 0.08));
    }
    /* Muescas arriba y abajo del troquel. Dos capas opacas con un agujero cada una; "intersect" deja los dos. */
    .cupon-cuota-cuerpo {
      mask:
        radial-gradient(circle var(--radio-muesca) at var(--corte) 0, #0000 98%, #000),
        radial-gradient(circle var(--radio-muesca) at var(--corte) 100%, #0000 98%, #000);
      mask-composite: intersect;
      -webkit-mask-composite: source-in;
    }
    .troquel {
      left: var(--corte);
      border-left: 2px dashed var(--oro);
    }
    /* El sello: marco y texto en cafetal, algo girado, como una marca de caja. Ancla estable de la animación. */
    .sello-pagada {
      display: inline-block;
      transform: rotate(-7deg);
      border: 2px solid var(--cafetal);
      border-radius: 0.25rem;
      color: var(--cafetal);
      font-family: var(--font-display);
      font-weight: 800;
      letter-spacing: 0.08em;
      text-transform: uppercase;
      padding: 0 0.4rem;
      line-height: 1.4;
    }
  `,
  template: `
    <div class="cupon-cuota h-full" [attr.data-situacion]="situacion()">
      <div class="cupon-cuota-cuerpo relative flex h-full rounded-lg bg-card">
        <div
          class="flex w-[var(--corte)] shrink-0 flex-col items-center justify-center px-1 py-3 text-center"
          [class.bg-hoja]="situacion() === situaciones.PAGADA"
        >
          <span class="text-xs uppercase tracking-wide text-muted-foreground">Cuota</span>
          <span class="cifras text-2xl font-bold leading-none text-tinta">{{
            cuota().numero
          }}</span>
        </div>
        <div class="troquel absolute inset-y-2 w-0" aria-hidden="true"></div>

        <div class="flex min-w-0 flex-1 flex-col gap-0.5 px-3 py-2.5">
          <p class="cifras text-base font-bold">{{ cuota().valor | dinero }}</p>
          @if (situacion() === situaciones.PAGADA) {
            <p class="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted-foreground">
              <!-- Solo el sello de la cuota recién pagada entra con animación (se decide cuando el sello
                   nace); los de cuotas ya pagadas aparecen quietos. data-sello-nuevo deja la decisión en
                   el DOM, que es lo que revisan las pruebas (jsdom no ejecuta animaciones). -->
              <span
                class="sello-pagada text-xs"
                data-sello="pagada"
                [animate.enter]="selloNuevo() ? 'anim-sello' : ''"
                [attr.data-sello-nuevo]="selloNuevo() ? '' : null"
                >Pagada</span
              >
              @if (pagadaEl(); as fecha) {
                <time class="whitespace-nowrap" [attr.datetime]="cuota().pagadaEn">{{ fecha }}</time>
              }
            </p>
          } @else {
            <!-- "Vence el" va en su propia línea y la fecha no se parte: así "18 sept 2027" no salta de
                 línea según el mes y todos los cupones quedan iguales. -->
            <p class="text-sm text-muted-foreground" data-testid="vence">
              <span class="block">Vence el</span
              >{{ ' ' }}<time class="whitespace-nowrap" [attr.datetime]="cuota().fechaVencimiento">{{
                vence()
              }}</time>
            </p>
            @if (situacion() === situaciones.VENCIDA) {
              <p class="text-sm font-semibold text-cereza" data-testid="vencida">Vencida</p>
            }
          }
        </div>
      </div>
    </div>
  `,
})
export class CuponCuotaComponent {
  readonly cuota = input.required<Cuota>();
  readonly situacion = input.required<SituacionCuota>();
  /** `true` solo para la cuota que se acaba de pagar en esta sesión: su sello entra con animación. */
  readonly selloNuevo = input(false);

  protected readonly situaciones = SITUACION_CUOTA;
  protected readonly vence = computed(() => fechaSolaCorta(this.cuota().fechaVencimiento));
  protected readonly pagadaEl = computed(() => {
    const instante = this.cuota().pagadaEn;
    return instante ? fechaCorta(instante) : '';
  });
}
