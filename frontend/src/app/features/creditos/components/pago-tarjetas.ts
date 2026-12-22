import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { DineroPipe } from '@/shared/ui/dinero.pipe';

import { Tarjeta, vencimientoCorto } from '../../tarjetas/models/tarjeta.model';

/** `id` del formulario del diálogo: Openpay.js agrega a él el campo oculto con el identificador del dispositivo. */
export const ID_FORMULARIO_PAGO_TARJETA = 'formulario-pago-tarjeta';

/** Textos de la sección; son constantes para que las pruebas y la pantalla digan lo mismo. */
export const MENSAJE_SIN_TARJETAS_PAGO = 'Todavía no tiene tarjetas guardadas.';
export const MENSAJE_TARJETAS_NO_CARGARON =
  'No se pudieron cargar sus tarjetas guardadas. Puede pagar en la página de Openpay.';
export const MENSAJE_LECTOR_NO_CARGO =
  'No se pudo preparar el pago con tarjeta guardada. Puede pagar en la página de Openpay.';

/** Estado de la lista de tarjetas: cargando, cargada o con la carga fallida. */
export type CargaTarjetasPago = 'cargando' | 'lista' | 'error';
/** Estado de Openpay.js: cargando sus scripts, listo para dar el identificador del dispositivo o con la carga fallida. */
export type LectorPago = 'preparando' | 'listo' | 'error';

/** Todo lo que la sección necesita para dibujarse; el contenedor lo arma y la sección no consulta nada. */
export interface EstadoPagoTarjeta {
  carga: CargaTarjetasPago;
  lector: LectorPago;
  tarjetas: readonly Tarjeta[];
  /** `true` mientras viaja el cobro con la tarjeta elegida. */
  pagando: boolean;
  /** Mensaje del último intento (rechazo o error), o `null`. */
  aviso: string | null;
}

/**
 * Sección "Pagar con una tarjeta guardada" del diálogo de pago (presentacional).
 *
 *  - con tarjetas: una lista de opciones (radios nativos, que ya se manejan con el teclado) con la marca,
 *    "•••• 1234" y "vence MM/AA"; la primera viene elegida. El botón "Pagar $X con esta tarjeta" avisa con `pagar`
 *    el id de la tarjeta elegida y queda deshabilitado mientras Openpay.js no esté listo y mientras se paga;
 *  - sin tarjetas: lo dice y enlaza a "Mis tarjetas";
 *  - con la lista o Openpay.js fallidos: un mensaje corto; la opción de la página de Openpay sigue disponible.
 *
 * El `<form>` solo agrupa las opciones (permite pagar con Enter) y es el elemento al que Openpay.js agrega el
 * identificador del dispositivo; no tiene campos de tarjeta. Los mensajes viven en una región `aria-live` que
 * existe siempre, para que un lector de pantalla anuncie los cambios.
 */
@Component({
  selector: 'app-pago-tarjetas',
  imports: [RouterLink, DineroPipe, ZardAlertComponent, ZardButtonComponent, ZardSkeletonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="flex flex-col gap-3" aria-labelledby="titulo-pago-tarjeta" data-testid="pago-tarjetas">
      <h3 id="titulo-pago-tarjeta" class="text-sm font-semibold">Pagar con una tarjeta guardada</h3>

      <!-- La región existe siempre: los lectores de pantalla solo anuncian cambios en una región ya presente. -->
      <div aria-live="polite" aria-atomic="true" class="empty:hidden" data-testid="aviso-tarjeta">
        @if (estado().carga === 'error') {
          <z-alert zType="destructive" zTitle="Tarjetas no disponibles" [zDescription]="mensajeLista" />
        } @else if (estado().lector === 'error') {
          <z-alert zType="destructive" zTitle="Pago con tarjeta no disponible" [zDescription]="mensajeLector" />
        }
        @if (estado().aviso; as aviso) {
          <z-alert zType="destructive" zTitle="No se pudo pagar con la tarjeta" [zDescription]="aviso" />
        }
      </div>

      @if (estado().carga === 'cargando') {
        <div class="flex flex-col gap-2" role="status" aria-busy="true">
          <span class="sr-only">Cargando sus tarjetas…</span>
          <z-skeleton class="h-12 w-full" />
        </div>
      } @else if (estado().carga === 'lista') {
        @if (estado().tarjetas.length === 0) {
          <p class="text-sm text-muted-foreground" data-testid="sin-tarjetas">
            {{ mensajeSinTarjetas }}
            <a routerLink="/tarjetas" class="underline underline-offset-2">Guardar una tarjeta</a>
          </p>
        } @else {
          <form [id]="idFormulario" class="flex flex-col gap-3" (submit)="enviar($event)">
            <fieldset class="flex flex-col gap-2">
              <legend class="sr-only">Tarjeta con la que pagar</legend>
              @for (tarjeta of estado().tarjetas; track tarjeta.id) {
                <label
                  class="flex min-h-11 cursor-pointer items-center gap-3 rounded-lg border border-border px-3 py-2 has-[:checked]:border-primary has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring"
                  data-testid="opcion-tarjeta"
                >
                  <input
                    type="radio"
                    name="tarjeta-pago"
                    class="size-4 shrink-0 accent-primary"
                    [value]="tarjeta.id"
                    [checked]="tarjeta.id === elegida()"
                    [disabled]="estado().pagando"
                    (change)="elegir(tarjeta.id)"
                  />
                  <span class="flex min-w-0 flex-wrap items-baseline gap-x-2">
                    <span class="font-medium capitalize">{{ tarjeta.marca ?? 'Tarjeta' }}</span>
                    @if (tarjeta.terminacion) {
                      <span class="cifras" aria-hidden="true">•••• {{ tarjeta.terminacion }}</span>
                      <span class="sr-only">terminada en {{ tarjeta.terminacion }}</span>
                    }
                    @if (vence(tarjeta); as v) {
                      <span class="text-sm text-muted-foreground">vence {{ v }}</span>
                    }
                  </span>
                </label>
              }
            </fieldset>

            <button
              type="submit"
              z-button
              class="h-11"
              [zLoading]="estado().pagando"
              [zDisabled]="!puedePagar()"
              [attr.aria-busy]="estado().pagando"
            >
              @if (estado().pagando) {
                Procesando el pago…
              } @else {
                Pagar {{ valor() | dinero }} con esta tarjeta
              }
            </button>
          </form>
        }
      }
    </section>
  `,
})
export class PagoTarjetasComponent {
  readonly estado = input.required<EstadoPagoTarjeta>();
  /** Lo que se cobrará (el valor de la cuota ya redondeado a pesos enteros). */
  readonly valor = input.required<number>();

  /** El cliente pidió pagar con la tarjeta de este id. */
  readonly pagar = output<string>();

  protected readonly idFormulario = ID_FORMULARIO_PAGO_TARJETA;
  protected readonly mensajeSinTarjetas = MENSAJE_SIN_TARJETAS_PAGO;
  protected readonly mensajeLista = MENSAJE_TARJETAS_NO_CARGARON;
  protected readonly mensajeLector = MENSAJE_LECTOR_NO_CARGO;

  /** La tarjeta que el cliente marcó; `null` mientras no marque otra distinta de la primera. */
  private readonly marcada = signal<string | null>(null);

  /** La tarjeta elegida: la marcada si todavía existe en la lista y, si no, la primera. */
  protected readonly elegida = computed(() => {
    const tarjetas = this.estado().tarjetas;
    const marcada = this.marcada();
    return tarjetas.find((t) => t.id === marcada)?.id ?? tarjetas[0]?.id ?? null;
  });

  protected readonly puedePagar = computed(
    () =>
      this.elegida() !== null &&
      this.estado().lector === 'listo' &&
      !this.estado().pagando,
  );

  protected elegir(id: string): void {
    this.marcada.set(id);
  }

  protected vence(tarjeta: Tarjeta): string | null {
    return vencimientoCorto(tarjeta);
  }

  protected enviar(evento: Event): void {
    // Sin esto el navegador recargaría la página al enviar el formulario.
    evento.preventDefault();
    const id = this.elegida();
    if (id !== null && this.puedePagar()) {
      this.pagar.emit(id);
    }
  }
}
