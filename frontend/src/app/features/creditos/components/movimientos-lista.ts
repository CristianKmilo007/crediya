import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { NgIcon, provideIcons } from '@ng-icons/core';
import { lucideBanknote, lucideCircleDot, lucideReceipt } from '@ng-icons/lucide';

import { ApiError } from '@/core/http/api-error';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { fechaExacta } from '@/shared/ui/fecha';

import { Movimiento, presentarMovimiento } from '../models/credito.model';

/**
 * La pestaña "Movimientos" (presentacional): el historial del crédito, del más reciente al más antiguo.
 *
 * Recibe todo por `input()`; el contenedor decide cuándo y qué pedir a la API porque acumula las páginas
 * (la paginación es por cursor y cada petición trae solo 20 movimientos).
 *
 * Estados:
 *  - `movimientos` es `null` mientras no se ha cargado nada: con `cargando` muestra esqueletos y con `error`
 *    una alerta con "Reintentar";
 *  - lista vacía → estado vacío;
 *  - con datos → la lista y, si hay más páginas, "Cargar más". Si pedir otra página falla, la alerta aparece
 *    encima del botón y los movimientos ya cargados se conservan.
 */
@Component({
  selector: 'app-movimientos-lista',
  imports: [
    NgIcon,
    DineroPipe,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
  ],
  viewProviders: [provideIcons({ lucideBanknote, lucideCircleDot, lucideReceipt })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (error(); as fallo) {
      <z-alert
        class="mb-3"
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar los movimientos"
        [zDescription]="fallo.mensaje"
      />
      <button z-button zType="outline" class="mb-3 h-10" type="button" (click)="reintentar.emit()">
        Reintentar
      </button>
    }

    @if (movimientos(); as lista) {
      @if (lista.length === 0) {
        <z-empty
          zTitle="Aún no hay movimientos"
          zDescription="Aquí verá el desembolso y cada pago que registre."
        />
      } @else {
        <ul
          class="flex flex-col gap-3"
          aria-label="Movimientos del crédito, del más reciente al más antiguo"
        >
          @for (movimiento of lista; track movimiento.id) {
            @let presentacion = presentar(movimiento.tipo);
            <li class="flex gap-3 rounded-lg border border-border bg-card p-4">
              <span
                class="flex size-10 shrink-0 items-center justify-center rounded-full bg-hoja text-cafetal"
                aria-hidden="true"
              >
                <ng-icon [name]="presentacion.icono" size="20" />
              </span>
              <div class="min-w-0 flex-1">
                <div class="flex flex-wrap items-baseline justify-between gap-x-3">
                  <h4 class="text-base font-semibold">
                    {{ presentacion.etiqueta }}
                    @if (movimiento.numeroCuota !== null) {
                      <span class="font-normal text-muted-foreground"
                        >· cuota {{ movimiento.numeroCuota }}</span
                      >
                    }
                  </h4>
                  <p class="cifras text-base font-bold">{{ movimiento.valor | dinero }}</p>
                </div>
                <div
                  class="mt-1 flex flex-wrap items-baseline justify-between gap-x-3 text-sm text-muted-foreground"
                >
                  <time [attr.datetime]="movimiento.ocurridoEn">{{
                    exacta(movimiento.ocurridoEn)
                  }}</time>
                  <p>
                    Saldo después:
                    <span class="cifras">{{ movimiento.saldoDespues | dinero }}</span>
                  </p>
                </div>
              </div>
            </li>
          }
        </ul>

        @if (hayMas()) {
          <div class="mt-4 flex justify-center">
            <button
              z-button
              zType="outline"
              class="h-10"
              type="button"
              [zLoading]="cargando()"
              [attr.aria-busy]="cargando()"
              (click)="cargarMas.emit()"
            >
              Cargar más
            </button>
          </div>
        }
      }
    } @else if (cargando()) {
      <div class="flex flex-col gap-3" role="status" aria-busy="true">
        <span class="sr-only">Cargando los movimientos…</span>
        @for (fila of esqueletos; track fila) {
          <z-skeleton class="h-20 w-full" />
        }
      </div>
    }
  `,
})
export class MovimientosListaComponent {
  /** Los movimientos acumulados; `null` mientras no se ha cargado la primera página. */
  readonly movimientos = input<readonly Movimiento[] | null>(null);
  readonly cargando = input(false);
  readonly error = input<ApiError | null>(null);
  /** `true` mientras el servidor tenga más páginas (el cursor no es `null`). */
  readonly hayMas = input(false);

  /** El cliente pidió la página siguiente. */
  readonly cargarMas = output<void>();
  /** El cliente pidió repetir la última petición que falló. */
  readonly reintentar = output<void>();

  protected readonly esqueletos = [1, 2, 3];
  protected readonly presentar = presentarMovimiento;
  protected readonly exacta = fechaExacta;
}
