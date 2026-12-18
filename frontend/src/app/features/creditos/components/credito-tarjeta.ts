import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardButtonComponent } from '@/shared/components/button';
import { ZardProgressComponent } from '@/shared/components/progress';
import { DineroPipe, formatearDinero } from '@/shared/ui/dinero.pipe';
import { EstadoCreditoBadgeComponent } from '@/shared/ui/estado-credito-badge';
import { fechaCorta, fechaSolaCorta } from '@/shared/ui/fecha';

import { CreditoResumen, porcentajePagado } from '../models/credito.model';

/**
 * Tarjeta de un crédito en "Mis créditos" (presentacional): su estado, el monto, el saldo pendiente, el avance
 * de las cuotas pagadas como barra de progreso y la próxima cuota, con el enlace "Ver detalle".
 *
 * La barra de progreso (`role="progressbar"`) lleva un nombre y un texto accesibles ("3 de 24 cuotas pagadas"),
 * y ese mismo texto se ve debajo de la barra: el color o el largo de la barra solos no bastan.
 */
@Component({
  selector: 'app-credito-tarjeta',
  imports: [
    RouterLink,
    DineroPipe,
    ZardButtonComponent,
    ZardProgressComponent,
    EstadoCreditoBadgeComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <article class="flex h-full flex-col rounded-lg border border-border bg-card p-5">
      <header class="flex items-start justify-between gap-3">
        <div>
          <h2 class="cifras text-2xl font-bold">{{ credito().monto | dinero }}</h2>
          <p class="text-sm text-muted-foreground">
            Desembolsado el
            <time [attr.datetime]="credito().desembolsadoEn">{{ desembolsado() }}</time>
          </p>
        </div>
        <app-estado-credito-badge [estado]="credito().estado" />
      </header>

      <dl class="mt-4 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
        <dt class="text-muted-foreground">Saldo pendiente</dt>
        <dd class="cifras text-right font-semibold">{{ credito().saldoPendiente | dinero }}</dd>
        <dt class="text-muted-foreground">Cuota mensual</dt>
        <dd class="cifras text-right">{{ credito().cuotaMensual | dinero }}</dd>
      </dl>

      <div class="mt-4">
        <z-progress
          class="h-2"
          [value]="porcentaje()"
          [attr.aria-label]="avance()"
          [attr.aria-valuetext]="avance()"
        />
        <p class="mt-1 text-sm text-muted-foreground" data-testid="avance">{{ avance() }}</p>
      </div>

      <div class="mt-4 flex-1 border-t border-border pt-4 text-sm">
        @if (credito().proximaCuota; as proxima) {
          <p class="font-medium">Próxima cuota: {{ proxima.numero }}</p>
          <p class="text-muted-foreground">
            Vence el
            <time [attr.datetime]="proxima.fechaVencimiento">{{ vence() }}</time>
            ·
            <span class="cifras font-semibold text-foreground">{{ proxima.valor | dinero }}</span>
          </p>
        } @else {
          <p class="font-medium text-cafetal">Crédito pagado</p>
          <p class="text-muted-foreground">No tiene cuotas pendientes.</p>
        }
      </div>

      <a
        z-button
        zType="outline"
        class="mt-4 h-10 w-full"
        [routerLink]="['/creditos', credito().id]"
        [attr.aria-label]="'Ver detalle del crédito de ' + montoTexto()"
      >
        Ver detalle
      </a>
    </article>
  `,
})
export class CreditoTarjetaComponent {
  readonly credito = input.required<CreditoResumen>();

  protected readonly porcentaje = computed(() =>
    porcentajePagado(this.credito().cuotasPagadas, this.credito().plazoMeses),
  );
  protected readonly avance = computed(
    () => `${this.credito().cuotasPagadas} de ${this.credito().plazoMeses} cuotas pagadas`,
  );
  protected readonly desembolsado = computed(() => fechaCorta(this.credito().desembolsadoEn));
  protected readonly vence = computed(() =>
    fechaSolaCorta(this.credito().proximaCuota?.fechaVencimiento ?? ''),
  );
  protected readonly montoTexto = computed(() => formatearDinero(this.credito().monto));
}
