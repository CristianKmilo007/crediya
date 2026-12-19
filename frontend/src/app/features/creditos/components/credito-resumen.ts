import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { DineroPipe } from '@/shared/ui/dinero.pipe';
import { EstadoCreditoBadgeComponent } from '@/shared/ui/estado-credito-badge';
import { fechaCorta } from '@/shared/ui/fecha';
import { TasaPipe } from '@/shared/ui/tasa.pipe';

import { CreditoDetalle } from '../models/credito.model';

/**
 * Resumen del crédito en su detalle (presentacional): monto, tasa efectiva anual, plazo, cuota mensual,
 * saldo pendiente, fecha de desembolso y estado, como una lista de términos (`dl`) que se acomoda en una,
 * dos o cuatro columnas según el ancho.
 */
@Component({
  selector: 'app-credito-resumen',
  imports: [DineroPipe, TasaPipe, EstadoCreditoBadgeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section
      class="rounded-lg border border-border bg-card p-5"
      aria-labelledby="titulo-resumen-credito"
    >
      <h2 id="titulo-resumen-credito" class="sr-only">Resumen del crédito</h2>
      <dl class="grid grid-cols-2 gap-x-4 gap-y-5 lg:grid-cols-4">
        <div>
          <dt class="text-sm text-muted-foreground">Monto</dt>
          <dd class="cifras text-xl font-bold">{{ credito().monto | dinero }}</dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Saldo pendiente</dt>
          <dd class="cifras text-xl font-bold text-cafetal">
            {{ credito().saldoPendiente | dinero }}
          </dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Cuota mensual</dt>
          <dd class="cifras text-lg font-semibold">{{ credito().cuotaMensual | dinero }}</dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Estado</dt>
          <dd class="mt-0.5"><app-estado-credito-badge [estado]="credito().estado" /></dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Tasa efectiva anual</dt>
          <dd class="cifras text-lg font-semibold">{{ credito().tasaEfectivaAnual | tasa: 2 }}</dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Plazo</dt>
          <dd class="cifras text-lg font-semibold">{{ credito().plazoMeses }} meses</dd>
        </div>
        <div>
          <dt class="text-sm text-muted-foreground">Desembolso</dt>
          <dd class="text-lg font-semibold">
            <time [attr.datetime]="credito().desembolsadoEn">{{ desembolsado() }}</time>
          </dd>
        </div>
      </dl>
    </section>
  `,
})
export class CreditoResumenComponent {
  readonly credito = input.required<CreditoDetalle>();

  protected readonly desembolsado = computed(() => fechaCorta(this.credito().desembolsadoEn));
}
