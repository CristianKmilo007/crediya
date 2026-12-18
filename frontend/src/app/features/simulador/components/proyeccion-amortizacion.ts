import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { ZardTableImports } from '@/shared/components/table';
import { ZardToggleGroupComponent, ZardToggleGroupItem } from '@/shared/components/toggle-group';
import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { GraficoSaldoComponent, PuntoSaldo } from '@/shared/ui/grafico-saldo';

import { proyectarAmortizacion } from '../models/amortizacion';
import { Simulacion } from '../models/simulacion.model';

type Vista = 'tabla' | 'grafico';

const OPCIONES_VISTA: ZardToggleGroupItem[] = [
  { value: 'tabla', label: 'Tabla' },
  { value: 'grafico', label: 'Gráfico' },
];

/**
 * Proyección indicativa de las cuotas (presentacional): tabla de amortización y gráfico del saldo, con
 * un selector Tabla/Gráfico.
 *
 * Los datos se derivan de la simulación con la función pura `proyectarAmortizacion` dentro de un
 * `computed` (equivalente a `useMemo`): se recalculan solo cuando cambia la simulación.
 * Se rotula como estimación porque las cuotas definitivas las calcula cartera al desembolsar.
 */
@Component({
  selector: 'app-proyeccion-amortizacion',
  imports: [DineroPipe, GraficoSaldoComponent, ZardToggleGroupComponent, ...ZardTableImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section aria-labelledby="titulo-proyeccion">
      <div class="mb-3 flex flex-wrap items-center justify-between gap-3">
        <h2 id="titulo-proyeccion" class="text-xl font-bold">Proyección de sus cuotas</h2>
        <z-toggle-group
          zMode="multiple"
          zType="outline"
          [zSpacing]="0"
          [zItems]="opciones"
          [zValue]="valorSelector()"
          (valueChange)="alCambiarVista($event)"
          aria-label="Ver la proyección como tabla o gráfico"
        />
      </div>
      <p class="mb-4 text-sm text-muted-foreground">
        Proyección indicativa. Las cuotas definitivas se calculan al desembolsar el crédito.
      </p>

      @if (vista() === 'tabla') {
        <div
          class="max-h-96 overflow-auto rounded-lg border border-border bg-card"
          tabindex="0"
          role="region"
          aria-label="Tabla de amortización, con desplazamiento"
        >
          <table z-table>
            <caption z-table-caption class="sr-only">
              Cuota a cuota: valor pagado, abono a capital, intereses y saldo pendiente
            </caption>
            <thead z-table-header class="sticky top-0 bg-card">
              <tr z-table-row>
                <th z-table-head scope="col">Cuota</th>
                <th z-table-head scope="col" class="text-right">Valor</th>
                <th z-table-head scope="col" class="text-right">Capital</th>
                <th z-table-head scope="col" class="text-right">Interés</th>
                <th z-table-head scope="col" class="text-right">Saldo</th>
              </tr>
            </thead>
            <tbody z-table-body>
              @for (fila of filas(); track fila.numero) {
                <tr z-table-row>
                  <td z-table-cell class="cifras">{{ fila.numero }}</td>
                  <td z-table-cell class="cifras text-right">{{ fila.cuota | dinero }}</td>
                  <td z-table-cell class="cifras text-right">{{ fila.capital | dinero }}</td>
                  <td z-table-cell class="cifras text-right">{{ fila.interes | dinero }}</td>
                  <td z-table-cell class="cifras text-right">{{ fila.saldo | dinero }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <div class="rounded-lg border border-border bg-card p-4">
          <app-grafico-saldo [puntos]="puntos()" />
        </div>
      }
    </section>
  `,
})
export class ProyeccionAmortizacionComponent {
  readonly simulacion = input.required<Simulacion>();

  protected readonly opciones = OPCIONES_VISTA;
  protected readonly vista = signal<Vista>('tabla');
  /**
   * El toggle-group de Zard permite "apagar" la opción activa al pulsarla de nuevo. Para que siempre haya
   * una vista elegida se le entrega un arreglo nuevo en cada cambio (`version`), lo que lo obliga a
   * volver a marcar la vista actual.
   */
  private readonly version = signal(0);
  protected readonly valorSelector = computed(() => {
    this.version();
    return [this.vista()];
  });

  protected readonly filas = computed(() => proyectarAmortizacion(this.simulacion()));

  protected readonly puntos = computed<PuntoSaldo[]>(() => [
    { mes: 0, saldo: this.simulacion().monto },
    ...this.filas().map((fila) => ({ mes: fila.numero, saldo: fila.saldo })),
  ]);

  protected alCambiarVista(valor: string | string[]): void {
    const elegidos = Array.isArray(valor) ? valor : [valor];
    const nueva = elegidos.find(
      (v): v is Vista => (v === 'tabla' || v === 'grafico') && v !== this.vista(),
    );
    if (nueva) {
      this.vista.set(nueva);
    }
    this.version.update((n) => n + 1);
  }
}
