import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { provideIcons } from '@ng-icons/core';
import { lucideTriangleAlert } from '@ng-icons/lucide';

import { ApiError } from '@/core/http/api-error';
import { Simulacion } from '@/features/simulador/models/simulacion.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { DineroPipe, formatearDinero } from '@/shared/ui/dinero.pipe';
import { formatearTasa } from '@/shared/ui/tasa.pipe';

import { porcentajeDeIngresos, superaCapacidadDePago } from '../models/solicitud.model';

/** Aviso cuando la cuota pasa del 30 % de los ingresos. No bloquea el envío: decide el analista. */
export const AVISO_CAPACIDAD_DE_PAGO =
  'Con esta cuota, la solicitud podría ser rechazada: supera el 30 % de sus ingresos mensuales.';

/**
 * Cuota estimada de la solicitud (presentacional): muestra la cuota mensual que devolvió la simulación y
 * qué parte de los ingresos declarados representa. Si pasa del 30 %, agrega una advertencia (no un
 * bloqueo: la regla la aplica el analista al aprobar, y el cliente puede enviar igual).
 *
 * Estados: faltan datos para calcular (mensaje de ayuda), consultando (esqueleto), espera por límite de
 * simulaciones (429), error con botón de reintento, o resultado. Todo llega por `input()`; el cálculo y la
 * llamada a la API viven en el contenedor.
 */
@Component({
  selector: 'app-estimacion-cuota',
  imports: [DineroPipe, ZardAlertComponent, ZardButtonComponent, ZardSkeletonComponent],
  viewProviders: [provideIcons({ lucideTriangleAlert })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section
      class="flex flex-col gap-3 rounded-lg border border-border bg-hoja/40 p-4"
      aria-labelledby="titulo-estimacion"
    >
      <h2
        id="titulo-estimacion"
        class="text-sm font-medium uppercase tracking-wide text-muted-foreground"
      >
        Cuota mensual estimada
      </h2>

      @if (error(); as fallo) {
        @if (enEspera()) {
          <z-alert
            zRole="status"
            zTitle="Alcanzó el límite de simulaciones"
            [zDescription]="mensajeEspera()"
          />
        } @else {
          <z-alert
            zType="destructive"
            zRole="alert"
            zTitle="No fue posible calcular la cuota"
            [zDescription]="fallo.mensaje"
          />
          <button
            z-button
            zType="outline"
            class="h-10 self-start"
            type="button"
            (click)="reintentar.emit()"
          >
            Intentar de nuevo
          </button>
        }
      } @else if (simulacion(); as s) {
        <div
          [class.opacity-60]="cargando()"
          class="transition-opacity"
          [attr.aria-busy]="cargando()"
        >
          <p class="cifras text-3xl font-extrabold text-cafetal" style="font-stretch: 108%">
            {{ s.cuotaMensual | dinero }}
          </p>
          <p class="text-sm text-muted-foreground">durante {{ s.plazoMeses }} meses</p>
          @if (porcentaje(); as p) {
            <p class="mt-2 text-base" data-testid="proporcion">
              Equivale al <strong class="cifras">{{ p }}</strong> de sus ingresos mensuales.
            </p>
          }
        </div>
        @if (excede()) {
          <z-alert
            zRole="status"
            zIcon="lucideTriangleAlert"
            class="border-oro"
            zTitle="Su cuota es alta frente a sus ingresos"
            [zDescription]="aviso"
          />
        }
      } @else if (cargando()) {
        <div class="flex flex-col gap-2" aria-hidden="true">
          <z-skeleton class="h-9 w-48 max-w-full" />
          <z-skeleton class="h-4 w-32" />
        </div>
      } @else {
        <p class="text-sm text-muted-foreground">
          Ingrese el monto y el plazo para ver su cuota estimada.
        </p>
      }

      <!-- Región "polite": un lector de pantalla anuncia la cuota cuando cambia (la advertencia, su alerta). -->
      <p class="sr-only" aria-live="polite" aria-atomic="true">{{ anuncio() }}</p>
    </section>
  `,
})
export class EstimacionCuotaComponent {
  readonly simulacion = input<Simulacion | null>(null);
  /** `true` mientras hay una consulta en curso. */
  readonly cargando = input(false);
  readonly error = input<ApiError | null>(null);
  /** `true` durante la pausa que impone un 429 `LIMITE_EXCEDIDO`. */
  readonly enEspera = input(false);
  readonly mensajeEspera = input('');
  /** Ingresos mensuales escritos en el formulario; `null` si están vacíos o no son válidos. */
  readonly ingresos = input<number | null>(null);
  /** El usuario pidió volver a calcular después de un error. */
  readonly reintentar = output<void>();

  protected readonly aviso = AVISO_CAPACIDAD_DE_PAGO;

  /** Parte de los ingresos que ocupa la cuota, con un decimal ("27,3 %"); `null` sin ingresos válidos. */
  protected readonly porcentaje = computed(() => {
    const s = this.simulacion();
    const valor = s ? porcentajeDeIngresos(s.cuotaMensual, this.ingresos()) : null;
    return valor === null ? null : formatearTasa(valor, 1);
  });

  protected readonly excede = computed(() => {
    const s = this.simulacion();
    return s ? superaCapacidadDePago(s.cuotaMensual, this.ingresos()) : false;
  });

  protected readonly anuncio = computed(() => {
    const s = this.simulacion();
    if (!s) {
      return '';
    }
    // Solo la cuota: la advertencia ya la anuncia su propia alerta (`role="status"`), y repetirla aquí
    // haría que un lector de pantalla la leyera dos veces.
    return `Cuota estimada de ${formatearDinero(s.cuotaMensual)} durante ${s.plazoMeses} meses.`;
  });
}
