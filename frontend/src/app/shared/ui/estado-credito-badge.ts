import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { ZardBadgeComponent } from '@/shared/components/badge';
import type { ZardBadgeTypeVariants } from '@/shared/components/badge/badge.variants';

/** Estados de un crédito tal como los envía el servicio cartera. */
export const ESTADO_CREDITO_BADGE = {
  VIGENTE: 'VIGENTE',
  PAGADO: 'PAGADO',
} as const;

export type EstadoCreditoBadge = (typeof ESTADO_CREDITO_BADGE)[keyof typeof ESTADO_CREDITO_BADGE];

/** Cómo se muestra cada estado: texto para el usuario y variante del badge de Zard. */
interface PresentacionEstadoCredito {
  etiqueta: string;
  tipo: ZardBadgeTypeVariants;
}

const PRESENTACION: Record<EstadoCreditoBadge, PresentacionEstadoCredito> = {
  VIGENTE: { etiqueta: 'Vigente', tipo: 'default' },
  PAGADO: { etiqueta: 'Pagado', tipo: 'secondary' },
};

/**
 * Presentación de un estado de crédito. Uno que el frontend aún no conoce se muestra tal cual, en gris
 * (`outline`), en vez de romper la pantalla.
 */
export function presentarEstadoCredito(estado: string): PresentacionEstadoCredito {
  return PRESENTACION[estado as EstadoCreditoBadge] ?? { etiqueta: estado, tipo: 'outline' };
}

/**
 * Molécula: el estado de un crédito como badge (`VIGENTE` → "Vigente", `PAGADO` → "Pagado"). Se construye igual
 * que `app-estado-solicitud-badge` y se compone con el `badge` de Zard, para que el estado se vea igual en la
 * lista y en el detalle.
 *
 * Es presentacional: solo recibe el estado por `input()`.
 */
@Component({
  selector: 'app-estado-credito-badge',
  imports: [ZardBadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<z-badge [zType]="presentacion().tipo" class="h-6 px-2.5 text-sm">{{
    presentacion().etiqueta
  }}</z-badge>`,
})
export class EstadoCreditoBadgeComponent {
  readonly estado = input.required<string>();

  protected readonly presentacion = computed(() => presentarEstadoCredito(this.estado()));
}
