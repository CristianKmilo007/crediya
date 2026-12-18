import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { crearCargaRemota } from '@/core/http/carga-remota';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { CreditoTarjetaComponent } from '../components/credito-tarjeta';
import { CreditosApi } from '../data-access/creditos.api';

/**
 * Página "Mis créditos" (`/creditos`, rol CLIENTE) — contenedor: carga la lista al abrirse y elige qué dibujar.
 *
 *  - cargando por primera vez → esqueletos con la forma de las tarjetas;
 *  - error → alerta con el mensaje de la API y "Reintentar" (si ya había datos, se conservan debajo);
 *  - sin créditos → estado vacío que explica cuándo aparecerá uno y enlaza a "Mis solicitudes";
 *  - con créditos → una tarjeta por crédito, el más reciente primero, en una o dos columnas.
 *
 * Equivalente en React: un componente de página con un `useQuery` y su `isPending / isError / data`.
 */
@Component({
  selector: 'app-creditos-page',
  imports: [
    RouterLink,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    EncabezadoPaginaComponent,
    CreditoTarjetaComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Mis créditos"
      descripcion="Consulte su saldo, sus cuotas y registre sus pagos."
    />

    @if (error(); as fallo) {
      <z-alert
        class="mb-3"
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar sus créditos"
        [zDescription]="fallo.mensaje"
      />
      <button z-button zType="outline" class="mb-4 h-10" type="button" (click)="cargar()">
        Reintentar
      </button>
    }

    @if (creditos(); as lista) {
      @if (lista.length === 0) {
        <z-empty
          zTitle="Aún no tiene créditos"
          zDescription="Cuando un analista apruebe una solicitud, su crédito aparecerá aquí."
        >
          <a z-button class="h-10" routerLink="/solicitudes">Ir a Mis solicitudes</a>
        </z-empty>
      } @else {
        <ul
          class="grid grid-cols-1 gap-4 lg:grid-cols-2"
          aria-label="Sus créditos, del más reciente al más antiguo"
        >
          @for (credito of lista; track credito.id) {
            <li>
              <app-credito-tarjeta [credito]="credito" />
            </li>
          }
        </ul>
      }
    } @else if (cargando()) {
      <div class="grid grid-cols-1 gap-4 lg:grid-cols-2" role="status" aria-busy="true">
        <span class="sr-only">Cargando sus créditos…</span>
        @for (tarjeta of esqueletos; track tarjeta) {
          <z-skeleton class="h-72 w-full" />
        }
      </div>
    }
  `,
})
export class CreditosPage {
  private readonly api = inject(CreditosApi);
  private readonly carga = crearCargaRemota(() => this.api.listar());

  protected readonly creditos = this.carga.datos;
  protected readonly cargando = this.carga.cargando;
  protected readonly error = this.carga.error;
  /** Dos tarjetas de relleno mientras llega la primera respuesta. */
  protected readonly esqueletos = [1, 2];

  constructor() {
    this.cargar();
  }

  protected cargar(): void {
    this.carga.cargar();
  }
}
