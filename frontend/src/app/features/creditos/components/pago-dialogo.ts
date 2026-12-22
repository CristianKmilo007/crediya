import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardAlertDialogImports } from '@/shared/components/alert-dialog';
import { ZardButtonComponent } from '@/shared/components/button';
import { DineroPipe, formatearDinero } from '@/shared/ui/dinero.pipe';

import { Pasarela, PASARELA, valorACobrar } from '../models/credito.model';
import {
  EstadoPagoTarjeta,
  MEDIO_PAGINA_OPENPAY,
  MENSAJE_LECTOR_NO_CARGO,
  MENSAJE_SIN_TARJETAS_PAGO,
  MENSAJE_TARJETAS_NO_CARGARON,
  PagoTarjetasComponent,
} from './pago-tarjetas';

/**
 * Diálogo de pago de una cuota (presentacional), construido con el alert-dialog de Zard.
 *
 * Un `alert-dialog` interrumpe al usuario para que decida: no se cierra al hacer clic fuera. Su estructura es la
 * misma en todos los modos y estados: encabezado (título y monto) → cuerpo (solo lo que el estado necesita) →
 * pie con "Cancelar" y UN solo botón principal.
 *
 * Encabezado: "Pagar la cuota N" y, debajo, la descripción accesible del diálogo, que empieza con el monto en
 * grande. Con Openpay es el valor que se cobrará (la cuota redondeada hacia arriba a pesos enteros, porque Openpay
 * Colombia solo acepta pesos enteros) y, si hay centavos, una línea pequeña con el valor exacto de la cuota; con la
 * pasarela simulada es el valor de la cuota.
 *
 * Cuerpo, según el estado:
 *  - pasarela simulada: nada más; la descripción dice que el pago es simulado y que no se piden datos;
 *  - Openpay sin `tarjetas` (o sin tarjetas guardadas, con la lista fallida o con Openpay.js fallido): solo la
 *    página de Openpay; el botón dice "Continuar a Openpay";
 *  - Openpay con tarjetas guardadas: el selector `app-pago-tarjetas` (una opción por tarjeta y "Otro medio de
 *    pago"). La primera tarjeta viene elegida, así que pagar con ella es un solo clic. Si la tarjeta que el
 *    cliente eligió (o con la que pagó) desaparece de la lista, no queda ninguna marcada y debe elegir otra;
 *  - `enCurso`: solo el aviso del pago en curso y "Cerrar"; con otro pago pendiente un cobro con tarjeta sería
 *    rechazado, así que no se ofrece;
 *  - `error`: una alerta con el mensaje; el botón pasa a "Reintentar" (o "Reintentar pago" en modo simulado). El
 *    contenedor reenvía la misma llave de idempotencia, de modo que el reintento no duplica el pago.
 *
 * Una región `aria-live` siempre presente (mientras `tarjetas` no sea `null`) anuncia los avisos del pago con
 * tarjeta: lista o Openpay.js fallidos y el rechazo del último cobro.
 *
 * Qué hace el botón principal depende de `medio`, la opción vigente: una tarjeta (emite `pagarConTarjeta` con su
 * id), la página de Openpay o el pago simulado (emiten `confirmar`). Regla de seguridad: mientras `medio` es
 * `null` (la lista aún carga y el cliente no ha elegido, o su tarjeta ya no está en la lista) el botón está
 * deshabilitado, de modo que un botón habilitado nunca cambia de tarjeta sin que el cliente haga clic.
 *
 * Mientras un pago viaja (`enviando` o el cobro con tarjeta) las opciones y "Cancelar" quedan deshabilitadas y el
 * diálogo no se puede cerrar de ninguna forma (Escape, clic en el fondo o "Cancelar") gracias a la entrada local
 * `zPreventClose` del alert-dialog de Zard (ver el README de `shared/components`).
 *
 * `abierto` es un `model()`: el contenedor lo enlaza con `[(abierto)]` y el diálogo lo pone en `false` al
 * cancelar o al pulsar Escape (equivale a un par `value` / `onChange` en React).
 */
@Component({
  selector: 'app-pago-dialogo',
  imports: [
    DineroPipe,
    PagoTarjetasComponent,
    RouterLink,
    ZardAlertComponent,
    ZardButtonComponent,
    ...ZardAlertDialogImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-alert-dialog [(zVisible)]="abierto" [zPreventClose]="ocupado()">
      <z-alert-dialog-header>
        <z-alert-dialog-title>Pagar la cuota {{ numero() }}</z-alert-dialog-title>
        <!-- La descripción existe siempre e incluye el monto: es lo que un lector de pantalla anuncia al abrir. -->
        <z-alert-dialog-description class="flex flex-col gap-1.5">
          <span class="cifras text-3xl font-semibold tracking-tight text-foreground" data-testid="valor-a-cobrar">
            {{ montoAPagar() | dinero }}
          </span>
          @if (hayRedondeo()) {
            <span class="text-xs" data-testid="aviso-redondeo">
              Cuota de {{ valor() | dinero }}, redondeada al peso.
            </span>
          }
          @if (descripcion(); as texto) {
            <span>{{ texto }}</span>
          }
        </z-alert-dialog-description>
      </z-alert-dialog-header>

      @if (tarjetas(); as estadoTarjetas) {
        <!-- La región existe siempre: los lectores de pantalla solo anuncian cambios en una región ya presente. -->
        <div
          aria-live="polite"
          aria-atomic="true"
          class="flex flex-col gap-2 empty:hidden"
          data-testid="aviso-tarjeta"
        >
          <!-- Con un pago en curso no se ofrece pagar con tarjeta, así que sus avisos tampoco se muestran. -->
          @if (enCurso() === null) {
            @if (estadoTarjetas.carga === 'error') {
              <z-alert zType="destructive" zTitle="Tarjetas no disponibles" [zDescription]="mensajeLista" />
            } @else if (estadoTarjetas.lector === 'error') {
              <z-alert
                zType="destructive"
                zTitle="Pago con tarjeta no disponible"
                [zDescription]="mensajeLector"
              />
            }
            @if (estadoTarjetas.aviso; as aviso) {
              <z-alert zType="destructive" zTitle="No se pudo pagar con la tarjeta" [zDescription]="aviso" />
            }
          }
        </div>

        @if (selectorVisible()) {
          <app-pago-tarjetas
            [estado]="estadoTarjetas"
            [elegido]="medio()"
            [deshabilitado]="ocupado()"
            (elegir)="marcada.set($event)"
          />
        } @else if (sinTarjetas()) {
          <p class="text-sm text-muted-foreground" data-testid="sin-tarjetas">
            {{ mensajeSinTarjetas }}
            <a routerLink="/tarjetas" class="underline underline-offset-2">Guardar una tarjeta</a>
          </p>
        }
      }

      @if (enCurso(); as aviso) {
        <z-alert
          zType="default"
          zRole="status"
          zTitle="Ya tiene un pago en curso"
          [zDescription]="aviso"
          data-testid="aviso-en-curso"
        />
      }

      @if (error(); as mensaje) {
        <z-alert
          zType="destructive"
          zRole="alert"
          [zTitle]="esOpenpay() ? 'No se pudo iniciar el pago' : 'No se pudo registrar el pago'"
          [zDescription]="mensaje"
        />
      }

      <z-alert-dialog-footer>
        <button
          type="button"
          z-button
          zType="outline"
          class="h-10"
          z-alert-dialog-close
          [disabled]="ocupado()"
        >
          {{ enCurso() ? 'Cerrar' : 'Cancelar' }}
        </button>
        @if (!enCurso()) {
          <button
            type="button"
            z-button
            class="h-10"
            [zLoading]="ocupado()"
            [zDisabled]="botonDeshabilitado()"
            [attr.aria-busy]="ocupado()"
            (click)="pagar()"
          >
            {{ textoDelBoton() }}
          </button>
        }
      </z-alert-dialog-footer>
    </z-alert-dialog>
  `,
})
export class PagoDialogoComponent {
  readonly abierto = model(false);
  readonly numero = input.required<number>();
  readonly valor = input.required<number>();
  /** `true` mientras la petición de pago está en curso. */
  readonly enviando = input(false);
  /** Mensaje de un error de conexión; con él el botón ofrece reintentar. */
  readonly error = input<string | null>(null);

  /** Aviso de un pago ya en curso para la cuota (`motivo` de cartera); con él no se ofrece pagar de nuevo. */
  readonly enCurso = input<string | null>(null);

  /** Pasarela activa; con `openpay` el monto es el que se cobrará y el pago sale por la página de Openpay. */
  readonly pasarela = input<Pasarela>(PASARELA.SIMULADA);

  /**
   * Estado del pago con tarjeta guardada. `null` (lo habitual) lo desactiva: pasarela simulada u Openpay sin
   * tarjetas disponibles, y el diálogo solo ofrece su pago de siempre.
   */
  readonly tarjetas = input<EstadoPagoTarjeta | null>(null);

  /** El cliente confirmó el pago (o pidió reintentarlo) por la página de Openpay o el pago simulado. */
  readonly confirmar = output<void>();

  /** El cliente pidió pagar con la tarjeta guardada de este id. */
  readonly pagarConTarjeta = output<string>();

  protected readonly mensajeSinTarjetas = MENSAJE_SIN_TARJETAS_PAGO;
  protected readonly mensajeLista = MENSAJE_TARJETAS_NO_CARGARON;
  protected readonly mensajeLector = MENSAJE_LECTOR_NO_CARGO;

  /**
   * La opción que el cliente eligió (un id de tarjeta o `MEDIO_PAGINA_OPENPAY`), o `null` si no ha elegido
   * ninguna: se guarda al marcar una opción y también al pagar con la tarjeta predeterminada.
   * Se reinicia cada vez que el diálogo se abre o se cierra y cuando cambia la cuota, para que un diálogo nuevo
   * empiece siempre con la opción predeterminada.
   */
  protected readonly marcada = linkedSignal<{ abierto: boolean; numero: number }, string | null>({
    source: () => ({ abierto: this.abierto(), numero: this.numero() }),
    computation: () => null,
  });

  protected readonly esOpenpay = computed(() => this.pasarela() === PASARELA.OPENPAY);
  protected readonly pagandoConTarjeta = computed(() => this.tarjetas()?.pagando ?? false);
  /** Hay un pago viajando (por la página de Openpay o con una tarjeta): el diálogo no se puede cerrar. */
  protected readonly ocupado = computed(() => this.enviando() || this.pagandoConTarjeta());

  /** Lo que Openpay cobrará: el valor de la cuota redondeado hacia arriba a pesos enteros. */
  private readonly valorCobrado = computed(() => valorACobrar(this.valor()));
  /** El monto del encabezado: lo que se cobrará con Openpay y el valor de la cuota en modo simulado. */
  protected readonly montoAPagar = computed(() => (this.esOpenpay() ? this.valorCobrado() : this.valor()));
  /** `true` si el cobro con Openpay difiere del valor de la cuota (la cuota tiene centavos). */
  protected readonly hayRedondeo = computed(() => this.esOpenpay() && this.valorCobrado() !== this.valor());

  /**
   * El selector solo aparece con Openpay, sin un pago en curso, con Openpay.js disponible y con la lista cargando
   * o cargada con al menos una tarjeta; en cualquier otro caso queda la página de Openpay como única opción.
   */
  protected readonly selectorVisible = computed(() => {
    const estado = this.tarjetas();
    return (
      estado !== null &&
      this.enCurso() === null &&
      estado.lector !== 'error' &&
      (estado.carga === 'cargando' || (estado.carga === 'lista' && estado.tarjetas.length > 0))
    );
  });

  /** La lista cargó y está vacía: el diálogo lo dice y enlaza a "Mis tarjetas". */
  protected readonly sinTarjetas = computed(() => {
    const estado = this.tarjetas();
    return (
      estado !== null &&
      this.enCurso() === null &&
      estado.lector !== 'error' &&
      estado.carga === 'lista' &&
      estado.tarjetas.length === 0
    );
  });

  /**
   * La opción vigente: el id de una tarjeta, `MEDIO_PAGINA_OPENPAY` (también para el pago simulado y para
   * todo diálogo sin selector) o `null` mientras no se pueda saber.
   *
   * Con el selector visible: la página de Openpay solo si el cliente la marcó; si no ha elegido nada, la primera
   * tarjeta; si eligió una tarjeta que sigue en la lista, esa. Es `null` mientras la lista carga y cuando la
   * tarjeta elegida ya no está (por ejemplo, se borró en otra pestaña): no se salta a otra tarjeta por su cuenta,
   * y el botón principal queda deshabilitado hasta que el cliente elija.
   */
  protected readonly medio = computed<string | null>(() => {
    const estado = this.tarjetas();
    if (!this.selectorVisible() || estado === null) {
      return MEDIO_PAGINA_OPENPAY;
    }
    const marcada = this.marcada();
    if (marcada === MEDIO_PAGINA_OPENPAY) {
      return marcada;
    }
    if (estado.carga !== 'lista') {
      return null;
    }
    if (marcada === null) {
      return estado.tarjetas[0].id;
    }
    return estado.tarjetas.find((t) => t.id === marcada)?.id ?? null;
  });

  /** `true` si el botón principal cobra con una tarjeta guardada. */
  private readonly pagaConTarjeta = computed(() => {
    const medio = this.medio();
    return medio !== null && medio !== MEDIO_PAGINA_OPENPAY;
  });

  /** Frase corta bajo el monto, o `null`: con el selector visible las propias opciones ya dicen el resto. */
  protected readonly descripcion = computed(() => {
    if (!this.esOpenpay()) {
      return 'Pago simulado: no se piden datos de tarjeta ni de cuenta bancaria.';
    }
    return this.selectorVisible() || this.enCurso() !== null
      ? null
      : 'Tarjeta, PSE o efectivo, en la página segura de Openpay.';
  });

  protected readonly botonDeshabilitado = computed(
    () =>
      this.medio() === null ||
      this.ocupado() ||
      (this.pagaConTarjeta() && this.tarjetas()?.lector !== 'listo'),
  );

  protected readonly textoDelBoton = computed(() => {
    if (this.medio() === null || this.pagaConTarjeta()) {
      return this.pagandoConTarjeta()
        ? 'Procesando el pago…'
        : `Pagar ${formatearDinero(this.valorCobrado())}`;
    }
    if (this.esOpenpay()) {
      return this.error() ? 'Reintentar' : 'Continuar a Openpay';
    }
    return this.error() ? 'Reintentar pago' : 'Pagar cuota';
  });

  /** Acción del botón principal: cobra con la tarjeta vigente o confirma por la página de Openpay / el pago simulado. */
  protected pagar(): void {
    const medio = this.medio();
    if (medio === null || this.botonDeshabilitado()) {
      return;
    }
    if (this.pagaConTarjeta()) {
      // Pagar también es elegir: si la tarjeta desaparece, el botón no pasa a cobrar otra.
      this.marcada.set(medio);
      this.pagarConTarjeta.emit(medio);
    } else {
      this.confirmar.emit();
    }
  }
}
