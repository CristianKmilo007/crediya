import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { ZardSkeletonComponent } from '@/shared/components/skeleton';

import { Tarjeta, vencimientoCorto } from '../../tarjetas/models/tarjeta.model';

/** `id` del formulario del diálogo: Openpay.js agrega a él el campo oculto con el identificador del dispositivo. */
export const ID_FORMULARIO_PAGO_TARJETA = 'formulario-pago-tarjeta';

/**
 * Valor de la opción "Otro medio de pago" (la página de Openpay). Nunca coincide con el id de una tarjeta, porque
 * los ids de Openpay son 20 caracteres alfanuméricos en minúscula y este valor tiene un guion.
 */
export const MEDIO_PAGINA_OPENPAY = 'pagina-openpay';

/** Textos del diálogo; son constantes para que las pruebas y la pantalla digan lo mismo. */
export const MENSAJE_SIN_TARJETAS_PAGO = 'Todavía no tiene tarjetas guardadas.';
export const MENSAJE_TARJETAS_NO_CARGARON =
  'No se pudieron cargar sus tarjetas guardadas. Puede pagar en la página de Openpay.';
export const MENSAJE_LECTOR_NO_CARGO =
  'No se pudo preparar el pago con tarjeta guardada. Puede pagar en la página de Openpay.';

/** Estado de la lista de tarjetas: cargando, cargada o con la carga fallida. */
export type CargaTarjetasPago = 'cargando' | 'lista' | 'error';
/** Estado de Openpay.js: cargando sus scripts, listo para dar el identificador del dispositivo o con la carga fallida. */
export type LectorPago = 'preparando' | 'listo' | 'error';

/** Todo lo que el diálogo necesita para dibujar el pago con tarjeta; el contenedor lo arma y nadie consulta nada. */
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
 * Selector del medio de pago del diálogo (presentacional): un grupo de opciones y ningún botón.
 *
 *  - mientras carga la lista: un esqueleto de una fila (con texto para lectores de pantalla);
 *  - con la lista cargada: una opción por tarjeta guardada (marca, "•••• 1234" y "vence MM/AA") y una última,
 *    "Otro medio de pago", que lleva a la página de Openpay. Son radios nativos con un mismo `name`, así que el
 *    teclado ya funciona. No se marca nada por su cuenta: la opción marcada llega en `elegido` y cada cambio
 *    sale por `elegir`; el diálogo decide qué hace su botón.
 *
 * El `<form>` solo agrupa las opciones y es el elemento al que Openpay.js agrega el identificador del dispositivo
 * al pagar; no tiene campos de tarjeta ni botón de envío. Los avisos y el caso sin tarjetas los dibuja el diálogo,
 * porque deben existir aunque este selector no se muestre.
 */
@Component({
  selector: 'app-pago-tarjetas',
  imports: [ZardSkeletonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (estado().carga === 'cargando') {
      <div role="status" aria-busy="true" data-testid="pago-tarjetas">
        <span class="sr-only">Cargando sus tarjetas…</span>
        <z-skeleton class="h-11 w-full" />
      </div>
    } @else {
      <form [id]="idFormulario" (submit)="evitarEnvio($event)" data-testid="pago-tarjetas">
        <fieldset class="flex flex-col gap-2">
          <legend class="sr-only">Medio de pago</legend>
          @for (tarjeta of estado().tarjetas; track tarjeta.id) {
            <label [class]="claseOpcion" data-testid="opcion-tarjeta">
              <input
                type="radio"
                name="medio-pago"
                class="size-4 shrink-0 accent-primary"
                [value]="tarjeta.id"
                [checked]="tarjeta.id === elegido()"
                [disabled]="deshabilitado()"
                (change)="elegir.emit(tarjeta.id)"
              />
              <span class="flex min-w-0 flex-1 items-baseline gap-2">
                <span class="truncate font-medium capitalize">{{ tarjeta.marca ?? 'Tarjeta' }}</span>
                @if (tarjeta.terminacion) {
                  <span class="cifras shrink-0" aria-hidden="true">•••• {{ tarjeta.terminacion }}</span>
                  <span class="sr-only">terminada en {{ tarjeta.terminacion }}</span>
                }
                @if (vence(tarjeta); as v) {
                  <span class="ml-auto shrink-0 text-xs text-muted-foreground">vence {{ v }}</span>
                }
              </span>
            </label>
          }
          <label [class]="claseOpcion" data-testid="opcion-otro-medio">
            <input
              type="radio"
              name="medio-pago"
              class="size-4 shrink-0 accent-primary"
              [value]="medioPaginaOpenpay"
              [checked]="elegido() === medioPaginaOpenpay"
              [disabled]="deshabilitado()"
              (change)="elegir.emit(medioPaginaOpenpay)"
            />
            <span class="flex min-w-0 flex-col">
              <span class="font-medium">Otro medio de pago</span>
              <span class="text-xs text-muted-foreground">Tarjeta nueva, PSE o efectivo, en Openpay</span>
            </span>
          </label>
        </fieldset>
      </form>
    }
  `,
})
export class PagoTarjetasComponent {
  readonly estado = input.required<EstadoPagoTarjeta>();
  /** La opción marcada: el id de una tarjeta, `MEDIO_PAGINA_OPENPAY` o `null` si todavía no hay ninguna. */
  readonly elegido = input<string | null>(null);
  /** `true` mientras viaja un pago: las opciones no se pueden cambiar. */
  readonly deshabilitado = input(false);

  /** El cliente marcó una opción: el id de una tarjeta o `MEDIO_PAGINA_OPENPAY`. */
  readonly elegir = output<string>();

  protected readonly idFormulario = ID_FORMULARIO_PAGO_TARJETA;
  protected readonly medioPaginaOpenpay = MEDIO_PAGINA_OPENPAY;

  /** Fila de una opción: el contorno y el foco los marca la fila entera, no solo el radio. */
  protected readonly claseOpcion =
    'flex min-h-11 cursor-pointer items-center gap-3 rounded-lg border border-border px-3 py-2 ' +
    'transition-colors not-has-[:disabled]:hover:bg-muted/50 ' +
    'has-[:checked]:border-primary has-[:checked]:bg-primary/5 has-[:focus-visible]:ring-2 ' +
    'has-[:focus-visible]:ring-ring has-[:disabled]:cursor-not-allowed has-[:disabled]:opacity-60';

  protected vence(tarjeta: Tarjeta): string | null {
    return vencimientoCorto(tarjeta);
  }

  protected evitarEnvio(evento: Event): void {
    // Sin esto el navegador recargaría la página si el formulario llegara a enviarse.
    evento.preventDefault();
  }
}
