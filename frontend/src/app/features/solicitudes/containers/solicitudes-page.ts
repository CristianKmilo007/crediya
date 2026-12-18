import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { crearCargaRemota } from '@/core/http/carga-remota';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { SolicitudesListaComponent } from '../components/solicitudes-lista';
import { SolicitudesApi } from '../data-access/solicitudes.api';

/**
 * Página "Mis solicitudes" (`/solicitudes`, rol CLIENTE) — contenedor: carga la lista al abrirse y
 * decide cuál de los cuatro estados dibujar.
 *
 *  - cargando por primera vez → esqueletos con la forma de la lista;
 *  - error → alerta con el mensaje de la API y un botón para reintentar (si ya había datos de una carga
 *    anterior, se conservan debajo);
 *  - sin solicitudes → estado vacío que invita a simular;
 *  - con solicitudes → la lista (tabla en pantallas anchas, tarjetas en angostas).
 *
 * Equivalente en React: un componente de página con un `useQuery` y su `isPending / isError / data`.
 */
@Component({
  selector: 'app-solicitudes-page',
  imports: [
    RouterLink,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    EncabezadoPaginaComponent,
    SolicitudesListaComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Mis solicitudes"
      descripcion="Consulte el estado de sus solicitudes de crédito."
    >
      <a z-button class="h-10" routerLink="/solicitudes/nueva">Nueva solicitud</a>
    </app-encabezado-pagina>

    @if (error(); as fallo) {
      <z-alert
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar sus solicitudes"
        [zDescription]="fallo.mensaje"
      />
      <button z-button zType="outline" class="mt-3 h-10" type="button" (click)="cargar()">
        Reintentar
      </button>
    }

    @if (solicitudes(); as lista) {
      @if (lista.length === 0) {
        <z-empty zTitle="Aún no tiene solicitudes" zDescription="Simule un crédito para empezar.">
          <a z-button class="h-10" routerLink="/">Simular un crédito</a>
        </z-empty>
      } @else {
        <app-solicitudes-lista [solicitudes]="lista" />
      }
    } @else if (cargando()) {
      <div class="flex flex-col gap-3" role="status" aria-busy="true">
        <span class="sr-only">Cargando sus solicitudes…</span>
        @for (fila of esqueletos; track fila) {
          <z-skeleton class="h-16 w-full" />
        }
      </div>
    }
  `,
})
export class SolicitudesPage {
  private readonly api = inject(SolicitudesApi);
  private readonly carga = crearCargaRemota(() => this.api.listarMias());

  protected readonly solicitudes = this.carga.datos;
  protected readonly cargando = this.carga.cargando;
  protected readonly error = this.carga.error;
  /** Tres filas de relleno mientras llega la primera respuesta. */
  protected readonly esqueletos = [1, 2, 3];

  constructor() {
    this.cargar();
  }

  protected cargar(): void {
    this.carga.cargar();
  }
}
