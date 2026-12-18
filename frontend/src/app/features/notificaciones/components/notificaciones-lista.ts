import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { NgIcon, provideIcons } from '@ng-icons/core';
import {
  lucideBanknote,
  lucideBell,
  lucideCircleCheck,
  lucideCircleX,
  lucideReceipt,
} from '@ng-icons/lucide';

import { FechaRelativaComponent } from '@/shared/ui/fecha-relativa';

import { Notificacion, presentarTipo, TIPO_NOTIFICACION } from '../models/notificacion.model';

/**
 * Lista de notificaciones (presentacional): un icono por tipo, el título del tipo, el mensaje y la fecha
 * relativa con la fecha exacta al pasar el cursor.
 *
 * El `mensaje` se pinta con interpolación (`{{ }}`), que Angular escapa: si trajera etiquetas HTML se
 * verían como texto y nunca se ejecutarían. Por eso no se usa `[innerHTML]`.
 */
@Component({
  selector: 'app-notificaciones-lista',
  imports: [NgIcon, FechaRelativaComponent],
  viewProviders: [
    provideIcons({ lucideBanknote, lucideBell, lucideCircleCheck, lucideCircleX, lucideReceipt }),
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul
      class="flex flex-col gap-3"
      aria-label="Sus notificaciones, de la más reciente a la más antigua"
    >
      @for (notificacion of notificaciones(); track notificacion.id) {
        @let presentacion = presentar(notificacion.tipo);
        <!-- animate.enter se evalúa cuando el <li> nace: solo las notificaciones que llegan con "Actualizar"
             (ids que no estaban en la lista anterior) entran con animación. data-nueva deja la decisión
             visible en el DOM (y es lo que revisan las pruebas, porque jsdom no ejecuta animaciones). -->
        <li
          class="flex gap-3 rounded-lg border border-border bg-card p-4"
          [animate.enter]="nuevas().has(notificacion.id) ? 'anim-aparece' : ''"
          [attr.data-nueva]="nuevas().has(notificacion.id) ? '' : null"
        >
          <span [class]="clasesIcono(notificacion.tipo)" aria-hidden="true">
            <ng-icon [name]="presentacion.icono" size="20" />
          </span>
          <div class="min-w-0 flex-1">
            <div class="flex flex-wrap items-baseline justify-between gap-x-3">
              <h2 class="text-base font-semibold">{{ presentacion.titulo }}</h2>
              <p class="text-sm text-muted-foreground">
                <app-fecha-relativa [instante]="notificacion.ocurridoEn" />
              </p>
            </div>
            <p class="mt-1 break-words text-base" data-testid="mensaje">
              {{ notificacion.mensaje }}
            </p>
          </div>
        </li>
      }
    </ul>
  `,
})
export class NotificacionesListaComponent {
  readonly notificaciones = input.required<readonly Notificacion[]>();
  /**
   * Ids de las notificaciones que llegaron en la última actualización y no estaban antes. Vacío en la primera
   * carga: lo que ya estaba al abrir la pantalla no se anima, solo lo que aparece después.
   */
  readonly nuevas = input<ReadonlySet<string>>(new Set());

  protected readonly presentar = presentarTipo;

  /** Círculo del icono: verde (hoja) para lo habitual y rojo suave (cereza) para una solicitud rechazada. */
  protected clasesIcono(tipo: string): string {
    const base = 'flex size-10 shrink-0 items-center justify-center rounded-full';
    return tipo === TIPO_NOTIFICACION.SOLICITUD_RECHAZADA
      ? `${base} bg-destructive/10 text-destructive`
      : `${base} bg-hoja text-cafetal`;
  }
}
