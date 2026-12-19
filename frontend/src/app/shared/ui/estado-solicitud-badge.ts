import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { ZardBadgeComponent } from '@/shared/components/badge';
import type { ZardBadgeTypeVariants } from '@/shared/components/badge/badge.variants';

/** Estados de una solicitud tal como los envía el servicio solicitudes. */
export const ESTADO_SOLICITUD = {
  PENDIENTE: 'PENDIENTE',
  APROBADA: 'APROBADA',
  RECHAZADA: 'RECHAZADA',
} as const;

export type EstadoSolicitud = (typeof ESTADO_SOLICITUD)[keyof typeof ESTADO_SOLICITUD];

/** Cómo se muestra cada estado: texto para el usuario y variante del badge de Zard. */
interface PresentacionEstado {
  etiqueta: string;
  tipo: ZardBadgeTypeVariants;
}

const PRESENTACION: Record<EstadoSolicitud, PresentacionEstado> = {
  PENDIENTE: { etiqueta: 'En revisión', tipo: 'secondary' },
  APROBADA: { etiqueta: 'Aprobada', tipo: 'default' },
  RECHAZADA: { etiqueta: 'Rechazada', tipo: 'destructive' },
};

/**
 * Presentación de un estado. Un estado que el frontend aún no conoce (el backend podría agregar uno) se
 * muestra tal cual, en gris, en vez de romper la pantalla.
 */
export function presentarEstadoSolicitud(estado: string): PresentacionEstado {
  return PRESENTACION[estado as EstadoSolicitud] ?? { etiqueta: estado, tipo: 'outline' };
}

/**
 * Molécula: el estado de una solicitud como badge (`PENDIENTE` → "En revisión", `APROBADA` → "Aprobada",
 * `RECHAZADA` → "Rechazada"). Se compone con el `badge` de Zard y la usan la lista del cliente y,
 * más adelante, la bandeja del analista, para que el estado se vea igual en todas partes.
 *
 * Es presentacional: solo recibe el estado por `input()`.
 */
@Component({
  selector: 'app-estado-solicitud-badge',
  imports: [ZardBadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<z-badge [zType]="presentacion().tipo" class="h-6 px-2.5 text-sm">{{
    presentacion().etiqueta
  }}</z-badge>`,
})
export class EstadoSolicitudBadgeComponent {
  readonly estado = input.required<string>();

  protected readonly presentacion = computed(() => presentarEstadoSolicitud(this.estado()));
}
