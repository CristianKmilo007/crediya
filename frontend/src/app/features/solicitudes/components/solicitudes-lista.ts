import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardButtonComponent } from '@/shared/components/button';
import { ZardTableImports } from '@/shared/components/table';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { fechaCorta, fechaExacta } from '@/shared/ui/fecha';
import {
  EstadoSolicitudBadgeComponent,
  ESTADO_SOLICITUD,
} from '@/shared/ui/estado-solicitud-badge';

import { Solicitud } from '../models/solicitud.model';

/**
 * Lista de las solicitudes del cliente (presentacional): recibe el arreglo por `input()` y no sabe de HTTP.
 *
 * Se dibuja de dos maneras con los mismos datos, y CSS decide cuál se ve:
 *  - desde 768 px de ancho, una tabla (fecha, monto, plazo, cuota, estado y detalle);
 *  - en pantallas angostas (360 px), una tarjeta por solicitud con los datos apilados, porque una
 *    tabla de seis columnas no cabe sin desplazamiento horizontal.
 * El contenido oculto con `display: none` tampoco lo lee un lector de pantalla, así que no se duplica.
 *
 * Cada estado agrega lo que le importa al cliente: las rechazadas muestran el motivo y las aprobadas
 * enlazan a "Mis créditos", donde cartera crea el crédito después de la aprobación.
 */
@Component({
  selector: 'app-solicitudes-lista',
  imports: [
    RouterLink,
    DineroPipe,
    ZardButtonComponent,
    EstadoSolicitudBadgeComponent,
    ...ZardTableImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="hidden rounded-lg border border-border bg-card md:block">
      <table z-table>
        <caption z-table-caption class="sr-only">
          Sus solicitudes de crédito, de la más reciente a la más antigua
        </caption>
        <thead z-table-header>
          <tr z-table-row>
            <th z-table-head scope="col">Fecha</th>
            <th z-table-head scope="col" class="text-right">Monto</th>
            <th z-table-head scope="col" class="text-right">Plazo</th>
            <th z-table-head scope="col" class="text-right">Cuota mensual</th>
            <th z-table-head scope="col">Estado</th>
            <th z-table-head scope="col">Detalle</th>
          </tr>
        </thead>
        <tbody z-table-body>
          @for (solicitud of solicitudes(); track solicitud.id) {
            <tr z-table-row>
              <td z-table-cell>
                <time
                  [attr.datetime]="solicitud.creadaEn"
                  [attr.title]="exacta(solicitud.creadaEn)"
                  >{{ corta(solicitud.creadaEn) }}</time
                >
              </td>
              <td z-table-cell class="cifras text-right">{{ solicitud.monto | dinero }}</td>
              <td z-table-cell class="cifras text-right">{{ solicitud.plazoMeses }} meses</td>
              <td z-table-cell class="cifras text-right">{{ solicitud.cuotaMensual | dinero }}</td>
              <td z-table-cell>
                <app-estado-solicitud-badge [estado]="solicitud.estado" />
              </td>
              <td z-table-cell class="max-w-xs whitespace-normal">
                @switch (solicitud.estado) {
                  @case (estados.RECHAZADA) {
                    <p class="text-sm">
                      <span class="font-medium">Motivo:</span> {{ solicitud.motivoRechazo }}
                    </p>
                  }
                  @case (estados.APROBADA) {
                    <a z-button zType="outline" class="h-10" routerLink="/creditos"
                      >Ver mis créditos</a
                    >
                  }
                  @default {
                    <span class="text-sm text-muted-foreground"
                      >Un analista la revisará pronto.</span
                    >
                  }
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    </div>

    <ul class="flex flex-col gap-3 md:hidden" aria-label="Sus solicitudes de crédito">
      @for (solicitud of solicitudes(); track solicitud.id) {
        <li class="rounded-lg border border-border bg-card p-4">
          <div class="flex items-start justify-between gap-3">
            <div>
              <p class="cifras text-xl font-bold">{{ solicitud.monto | dinero }}</p>
              <p class="text-sm text-muted-foreground">
                <time
                  [attr.datetime]="solicitud.creadaEn"
                  [attr.title]="exacta(solicitud.creadaEn)"
                  >{{ corta(solicitud.creadaEn) }}</time
                >
              </p>
            </div>
            <app-estado-solicitud-badge [estado]="solicitud.estado" />
          </div>
          <dl class="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
            <dt class="text-muted-foreground">Plazo</dt>
            <dd class="cifras text-right">{{ solicitud.plazoMeses }} meses</dd>
            <dt class="text-muted-foreground">Cuota mensual</dt>
            <dd class="cifras text-right">{{ solicitud.cuotaMensual | dinero }}</dd>
          </dl>
          @switch (solicitud.estado) {
            @case (estados.RECHAZADA) {
              <p class="mt-3 border-t border-border pt-3 text-sm">
                <span class="font-medium">Motivo:</span> {{ solicitud.motivoRechazo }}
              </p>
            }
            @case (estados.APROBADA) {
              <a z-button zType="outline" class="mt-3 h-10 w-full" routerLink="/creditos"
                >Ver mis créditos</a
              >
            }
            @default {
              <p class="mt-3 border-t border-border pt-3 text-sm text-muted-foreground">
                Un analista la revisará pronto.
              </p>
            }
          }
        </li>
      }
    </ul>
  `,
})
export class SolicitudesListaComponent {
  readonly solicitudes = input.required<readonly Solicitud[]>();

  protected readonly estados = ESTADO_SOLICITUD;
  protected readonly corta = fechaCorta;
  protected readonly exacta = fechaExacta;
}
