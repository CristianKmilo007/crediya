import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  porcentajeDeIngresos,
  PORCENTAJE_MAXIMO_CUOTA,
  Solicitud,
  superaCapacidadDePago,
} from '@/features/solicitudes/models/solicitud.model';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardTableImports } from '@/shared/components/table';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { ESTADO_SOLICITUD, EstadoSolicitudBadgeComponent } from '@/shared/ui/estado-solicitud-badge';
import { FechaRelativaComponent } from '@/shared/ui/fecha-relativa';
import { formatearTasa } from '@/shared/ui/tasa.pipe';

/** Texto visible que marca una solicitud cuya cuota pasa del límite (no depende de un tooltip). */
export const TEXTO_SUPERA_LIMITE = `Supera el ${PORCENTAJE_MAXIMO_CUOTA} % de los ingresos`;
/** Por qué "Aprobar" está deshabilitado en esas solicitudes. */
export const TEXTO_APROBAR_BLOQUEADO = `No se puede aprobar: la cuota supera el ${PORCENTAJE_MAXIMO_CUOTA} % de los ingresos. Puede rechazarla.`;

/** Una solicitud con lo que la pantalla calcula de ella: la parte de los ingresos y si pasa del límite. */
interface Fila {
  solicitud: Solicitud;
  /** La cuota como parte de los ingresos con un decimal ("34,6 %"); "—" si no hay ingresos con qué comparar. */
  porcentaje: string;
  /** `true` si la cuota supera el 30 % de los ingresos (compara en centavos enteros, ver `superaCapacidadDePago`). */
  supera: boolean;
  pendiente: boolean;
  rechazada: boolean;
}

/**
 * Lista de la bandeja del analista (presentacional): recibe las solicitudes ya ordenadas por `input()` y no
 * sabe de HTTP ni de diálogos; avisa con `aprobar` y `rechazar` cuál solicitud eligió el analista.
 *
 * Se dibuja de dos maneras con los mismos datos, y CSS decide cuál se ve (como en "Mis solicitudes"):
 *  - desde 1280 px de ancho, una tabla con su `caption`;
 *  - en pantallas más angostas, una tarjeta por solicitud. Una tabla de nueve columnas no cabe sin
 *    desplazamiento horizontal, y lo oculto con `display: none` tampoco lo lee un lector de pantalla.
 *
 * Cada fila muestra: cliente (el servicio solo entrega su identificador), monto, plazo, cuota, ingresos
 * declarados, la cuota como parte de los ingresos, cuándo se recibió y el estado. Las pendientes ofrecen
 * Aprobar y Rechazar; las resueltas muestran cuándo se resolvieron y, las rechazadas, su motivo.
 *
 * Regla del 30 %: si la cuota supera el 30 % de los ingresos la fila lo dice con texto visible, "Aprobar"
 * queda deshabilitado y se explica por qué. Exactamente 30 % sí se puede aprobar.
 */
@Component({
  selector: 'app-bandeja-lista',
  imports: [
    DineroPipe,
    ZardButtonComponent,
    EstadoSolicitudBadgeComponent,
    FechaRelativaComponent,
    ...ZardTableImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="hidden rounded-lg border border-border bg-card xl:block">
      <table z-table>
        <caption z-table-caption class="sr-only">
          Solicitudes de crédito según el filtro elegido, con los datos que necesita para decidir
        </caption>
        <thead z-table-header>
          <tr z-table-row>
            <th z-table-head scope="col">Cliente</th>
            <th z-table-head scope="col" class="text-right">Monto</th>
            <th z-table-head scope="col" class="text-right">Plazo</th>
            <th z-table-head scope="col" class="text-right">Cuota</th>
            <th z-table-head scope="col" class="text-right">Ingresos</th>
            <th z-table-head scope="col">Cuota / ingresos</th>
            <th z-table-head scope="col">Recibida</th>
            <th z-table-head scope="col">Estado</th>
            <th z-table-head scope="col">Acciones</th>
          </tr>
        </thead>
        <tbody z-table-body>
          @for (fila of filas(); track fila.solicitud.id) {
            @let s = fila.solicitud;
            <tr z-table-row>
              <td z-table-cell class="cifras font-medium">{{ s.clienteId }}</td>
              <td z-table-cell class="cifras text-right">{{ s.monto | dinero }}</td>
              <td z-table-cell class="cifras text-right">{{ s.plazoMeses }} meses</td>
              <td z-table-cell class="cifras text-right">{{ s.cuotaMensual | dinero }}</td>
              <td z-table-cell class="cifras text-right">{{ s.ingresosMensuales | dinero }}</td>
              <td z-table-cell>
                <span class="cifras">{{ fila.porcentaje }}</span>
                @if (fila.supera) {
                  <span
                    class="block text-sm font-semibold text-cereza"
                    [id]="'supera-tabla-' + s.id"
                    >{{ textoSupera }}</span
                  >
                }
              </td>
              <td z-table-cell><app-fecha-relativa [instante]="s.creadaEn" /></td>
              <td z-table-cell>
                <app-estado-solicitud-badge [estado]="s.estado" />
                @if (s.resueltaEn) {
                  <p class="mt-1 text-sm text-muted-foreground">
                    Resuelta <app-fecha-relativa [instante]="s.resueltaEn" />
                  </p>
                }
                @if (fila.rechazada) {
                  <div class="mt-1 max-w-64 whitespace-normal text-sm">
                    <span class="font-medium">Motivo:</span> {{ s.motivoRechazo }}
                  </div>
                }
              </td>
              <td z-table-cell>
                @if (fila.pendiente) {
                  <div class="flex gap-2">
                    <button
                      z-button
                      type="button"
                      class="h-10"
                      [zDisabled]="bloqueada() || fila.supera"
                      [attr.aria-describedby]="fila.supera ? 'supera-tabla-' + s.id : null"
                      (click)="aprobar.emit(s)"
                    >
                      Aprobar<span class="sr-only"> la solicitud de {{ s.clienteId }}</span>
                    </button>
                    <button
                      z-button
                      zType="outline"
                      type="button"
                      class="h-10"
                      [zDisabled]="bloqueada()"
                      (click)="rechazar.emit(s)"
                    >
                      Rechazar<span class="sr-only"> la solicitud de {{ s.clienteId }}</span>
                    </button>
                  </div>
                  @if (fila.supera) {
                    <p class="mt-2 max-w-64 whitespace-normal text-sm text-muted-foreground">
                      {{ textoBloqueado }}
                    </p>
                  }
                } @else {
                  <span class="text-muted-foreground" aria-hidden="true">—</span>
                  <span class="sr-only">Sin acciones: la solicitud ya fue resuelta</span>
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    </div>

    <ul class="flex flex-col gap-3 xl:hidden" aria-label="Solicitudes de crédito">
      @for (fila of filas(); track fila.solicitud.id) {
        @let s = fila.solicitud;
        <li class="rounded-lg border border-border bg-card p-4">
          <div class="flex items-start justify-between gap-3">
            <div>
              <p class="text-sm text-muted-foreground">
                Cliente <span class="cifras font-medium text-foreground">{{ s.clienteId }}</span>
              </p>
              <p class="cifras text-xl font-bold">{{ s.monto | dinero }}</p>
              <p class="text-sm text-muted-foreground">
                Recibida <app-fecha-relativa [instante]="s.creadaEn" />
              </p>
            </div>
            <app-estado-solicitud-badge [estado]="s.estado" />
          </div>

          <dl class="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
            <dt class="text-muted-foreground">Plazo</dt>
            <dd class="cifras text-right">{{ s.plazoMeses }} meses</dd>
            <dt class="text-muted-foreground">Cuota</dt>
            <dd class="cifras text-right">{{ s.cuotaMensual | dinero }}</dd>
            <dt class="text-muted-foreground">Ingresos</dt>
            <dd class="cifras text-right">{{ s.ingresosMensuales | dinero }}</dd>
            <dt class="text-muted-foreground">Cuota / ingresos</dt>
            <dd class="cifras text-right">{{ fila.porcentaje }}</dd>
          </dl>

          @if (fila.supera) {
            <p class="mt-2 text-sm font-semibold text-cereza" [id]="'supera-tarjeta-' + s.id">
              {{ textoSupera }}
            </p>
          }
          @if (s.resueltaEn) {
            <p class="mt-2 text-sm text-muted-foreground">
              Resuelta <app-fecha-relativa [instante]="s.resueltaEn" />
            </p>
          }
          @if (fila.rechazada) {
            <p class="mt-2 border-t border-border pt-2 text-sm">
              <span class="font-medium">Motivo:</span> {{ s.motivoRechazo }}
            </p>
          }

          @if (fila.pendiente) {
            <div class="mt-3 flex flex-wrap gap-2 border-t border-border pt-3">
              <button
                z-button
                type="button"
                class="h-10 flex-1"
                [zDisabled]="bloqueada() || fila.supera"
                [attr.aria-describedby]="fila.supera ? 'supera-tarjeta-' + s.id : null"
                (click)="aprobar.emit(s)"
              >
                Aprobar<span class="sr-only"> la solicitud de {{ s.clienteId }}</span>
              </button>
              <button
                z-button
                zType="outline"
                type="button"
                class="h-10 flex-1"
                [zDisabled]="bloqueada()"
                (click)="rechazar.emit(s)"
              >
                Rechazar<span class="sr-only"> la solicitud de {{ s.clienteId }}</span>
              </button>
            </div>
            @if (fila.supera) {
              <p class="mt-2 text-sm text-muted-foreground">{{ textoBloqueado }}</p>
            }
          }
        </li>
      }
    </ul>
  `,
})
export class BandejaListaComponent {
  /** Las solicitudes en el orden en que se muestran (el contenedor las ordena). */
  readonly solicitudes = input.required<readonly Solicitud[]>();
  /** `true` mientras hay una acción o una recarga en curso: deshabilita Aprobar y Rechazar. */
  readonly bloqueada = input(false);

  /** El analista pidió aprobar esta solicitud (todavía falta su confirmación). */
  readonly aprobar = output<Solicitud>();
  /** El analista pidió rechazar esta solicitud. */
  readonly rechazar = output<Solicitud>();

  protected readonly textoSupera = TEXTO_SUPERA_LIMITE;
  protected readonly textoBloqueado = TEXTO_APROBAR_BLOQUEADO;

  protected readonly filas = computed<Fila[]>(() =>
    this.solicitudes().map((solicitud) => {
      const porcentaje = porcentajeDeIngresos(solicitud.cuotaMensual, solicitud.ingresosMensuales);
      return {
        solicitud,
        porcentaje: porcentaje === null ? '—' : formatearTasa(porcentaje, 1),
        supera: superaCapacidadDePago(solicitud.cuotaMensual, solicitud.ingresosMensuales),
        pendiente: solicitud.estado === ESTADO_SOLICITUD.PENDIENTE,
        rechazada: solicitud.estado === ESTADO_SOLICITUD.RECHAZADA,
      };
    }),
  );
}
