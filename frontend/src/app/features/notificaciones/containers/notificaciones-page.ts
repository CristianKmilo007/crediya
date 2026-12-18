import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { map } from 'rxjs';

import { NgIcon, provideIcons } from '@ng-icons/core';
import { lucideRefreshCw } from '@ng-icons/lucide';

import { crearCargaRemota } from '@/core/http/carga-remota';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { NotificacionesListaComponent } from '../components/notificaciones-lista';
import { NotificacionesApi } from '../data-access/notificaciones.api';

/**
 * Página "Notificaciones" (`/notificaciones`, rol CLIENTE) — contenedor: carga la lista al abrirse y cada
 * vez que el cliente pulsa "Actualizar". No hay sondeo automático (polling): la lista no cambia sola.
 *
 * Mientras se actualiza, la lista anterior sigue visible y el botón queda ocupado; si la actualización
 * falla, el aviso de error aparece sin borrar lo que ya se mostraba.
 */
@Component({
  selector: 'app-notificaciones-page',
  imports: [
    NgIcon,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    EncabezadoPaginaComponent,
    NotificacionesListaComponent,
  ],
  viewProviders: [provideIcons({ lucideRefreshCw })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Notificaciones"
      descripcion="Avisos sobre sus solicitudes, créditos y pagos."
    >
      <button
        z-button
        zType="outline"
        class="h-10"
        type="button"
        [zLoading]="cargando()"
        [attr.aria-busy]="cargando()"
        (click)="cargar()"
      >
        <ng-icon name="lucideRefreshCw" aria-hidden="true" />
        Actualizar
      </button>
    </app-encabezado-pagina>

    @if (error(); as fallo) {
      <z-alert
        class="mb-4"
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar sus notificaciones"
        [zDescription]="fallo.mensaje"
      />
    }

    @if (recibidas(); as r) {
      @if (r.lista.length === 0) {
        <z-empty
          zTitle="No tiene notificaciones."
          zDescription="Aquí verá los avisos sobre sus solicitudes, créditos y pagos."
        />
      } @else {
        <app-notificaciones-lista [notificaciones]="r.lista" [nuevas]="r.nuevas" />
      }
    } @else if (cargando()) {
      <div class="flex flex-col gap-3" role="status" aria-busy="true">
        <span class="sr-only">Cargando sus notificaciones…</span>
        @for (fila of esqueletos; track fila) {
          <z-skeleton class="h-20 w-full" />
        }
      </div>
    }
  `,
})
export class NotificacionesPage {
  private readonly api = inject(NotificacionesApi);

  /** Ids ya mostrados; `null` hasta la primera respuesta (la primera carga no marca nada como nueva). */
  private idsConocidos: ReadonlySet<string> | null = null;

  /**
   * La lista junto con los ids que llegaron en esta respuesta y no estaban en la anterior. Se calcula al
   * recibir la respuesta (no en un `computed` ni en un `effect`) para que la marca ya esté lista cuando la
   * lista dibuja sus elementos: `animate.enter` solo mira el valor en el instante en que el elemento nace.
   * Una respuesta que falla o se cancela no toca `idsConocidos`.
   */
  private readonly carga = crearCargaRemota(() =>
    this.api.listar().pipe(
      map((lista) => {
        const ids = new Set(lista.map((notificacion) => notificacion.id));
        const previos = this.idsConocidos;
        const nuevas = previos === null ? new Set<string>() : new Set([...ids].filter((id) => !previos.has(id)));
        this.idsConocidos = ids;
        return { lista, nuevas };
      }),
    ),
  );

  protected readonly recibidas = this.carga.datos;
  protected readonly cargando = this.carga.cargando;
  protected readonly error = this.carga.error;
  protected readonly esqueletos = [1, 2, 3, 4];

  constructor() {
    this.cargar();
  }

  protected cargar(): void {
    this.carga.cargar();
  }
}
