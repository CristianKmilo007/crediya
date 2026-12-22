import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { NgIcon, provideIcons } from '@ng-icons/core';
import { lucideCreditCard, lucideTrash2 } from '@ng-icons/lucide';

import { ZardButtonComponent } from '@/shared/components/button';

import { nombreTipoTarjeta, Tarjeta, vencimientoCorto } from '../models/tarjeta.model';

/**
 * Lista de tarjetas guardadas (presentacional): por tarjeta, la marca, "•••• 1234", el titular, "Vence MM/AA" y
 * el banco y tipo cuando Openpay los informa, con un botón "Borrar" que avisa con `borrar`.
 *
 * Los puntos de "•••• 1234" son decorativos (`aria-hidden`); el lector de pantalla oye "terminada en 1234".
 */
@Component({
  selector: 'app-tarjetas-lista',
  imports: [NgIcon, ZardButtonComponent],
  viewProviders: [provideIcons({ lucideCreditCard, lucideTrash2 })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="flex flex-col gap-3" aria-label="Tarjetas guardadas">
      @for (tarjeta of tarjetas(); track tarjeta.id) {
        <li
          class="flex items-start justify-between gap-3 rounded-lg border border-border bg-card p-4"
          data-testid="tarjeta"
        >
          <div class="flex min-w-0 items-start gap-3">
            <ng-icon
              name="lucideCreditCard"
              class="mt-1 shrink-0 text-xl text-muted-foreground"
              aria-hidden="true"
            />
            <div class="min-w-0">
              <p class="font-semibold">
                <span class="capitalize" data-testid="tarjeta-marca">{{
                  tarjeta.marca ?? 'Tarjeta'
                }}</span>
                @if (tarjeta.terminacion) {
                  <span class="cifras" aria-hidden="true"> •••• {{ tarjeta.terminacion }}</span>
                  <span class="sr-only"> terminada en {{ tarjeta.terminacion }}</span>
                }
              </p>
              @if (tarjeta.titular) {
                <p class="truncate text-sm text-muted-foreground" data-testid="tarjeta-titular">
                  {{ tarjeta.titular }}
                </p>
              }
              @if (vencimiento(tarjeta); as vence) {
                <p class="text-sm text-muted-foreground">Vence {{ vence }}</p>
              }
              @if (detalle(tarjeta); as extra) {
                <p class="text-sm text-muted-foreground" data-testid="tarjeta-detalle">
                  {{ extra }}
                </p>
              }
            </div>
          </div>
          <button
            z-button
            zType="outline"
            class="h-10 shrink-0"
            type="button"
            [attr.aria-label]="'Borrar ' + descripcion(tarjeta)"
            (click)="borrar.emit(tarjeta)"
          >
            <ng-icon name="lucideTrash2" aria-hidden="true" />
            Borrar
          </button>
        </li>
      }
    </ul>
  `,
})
export class TarjetasListaComponent {
  readonly tarjetas = input.required<readonly Tarjeta[]>();

  /** El cliente pidió borrar esta tarjeta (la confirmación la pide quien usa este componente). */
  readonly borrar = output<Tarjeta>();

  protected vencimiento(tarjeta: Tarjeta): string | null {
    return vencimientoCorto(tarjeta);
  }

  /** Banco y tipo ("Bancolombia · Crédito"), solo con lo que Openpay informó. */
  protected detalle(tarjeta: Tarjeta): string | null {
    const partes = [tarjeta.banco, nombreTipoTarjeta(tarjeta.tipo)].filter(
      (parte): parte is string => !!parte,
    );
    return partes.length > 0 ? partes.join(' · ') : null;
  }

  /** Nombre accesible de la tarjeta para el botón: "tarjeta visa terminada en 1234". */
  protected descripcion(tarjeta: Tarjeta): string {
    const marca = tarjeta.marca ? ` ${tarjeta.marca}` : '';
    const fin = tarjeta.terminacion ? ` terminada en ${tarjeta.terminacion}` : '';
    return `tarjeta${marca}${fin}`;
  }
}
