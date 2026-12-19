import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { fechaExacta, fechaRelativa } from './fecha';

/**
 * Molécula: una fecha como texto relativo ("hace 5 minutos") dentro de un `<time>`. Con el cursor encima
 * muestra la fecha y hora exactas (`title`), y esa misma fecha va en un texto solo para lectores de
 * pantalla, porque ellos no pasan el cursor ni leen el `title` de forma fiable.
 *
 * Es presentacional: recibe el instante ISO por `input()`. El texto relativo se calcula al pintar; no se
 * actualiza solo con el paso del tiempo (la pantalla ofrece "Actualizar").
 */
@Component({
  selector: 'app-fecha-relativa',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<time [attr.datetime]="instante()" [attr.title]="exacta()"
    >{{ relativa() }}<span class="sr-only">, {{ exacta() }}</span></time
  >`,
})
export class FechaRelativaComponent {
  /** Instante ISO-8601 del evento, tal como lo entrega la API. */
  readonly instante = input.required<string>();

  protected readonly relativa = computed(() => fechaRelativa(this.instante()));
  protected readonly exacta = computed(() => fechaExacta(this.instante()));
}
