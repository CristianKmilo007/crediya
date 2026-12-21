import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';

import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardAlertDialogImports } from '@/shared/components/alert-dialog';
import { ZardButtonComponent } from '@/shared/components/button';
import { DineroPipe } from '@/shared/ui/dinero.pipe';

import { Pasarela, PASARELA, valorACobrar } from '../models/credito.model';

/**
 * Diálogo de confirmación de un pago (presentacional), construido con el alert-dialog de Zard.
 *
 * Un `alert-dialog` interrumpe al usuario para que decida: no se cierra al hacer clic fuera. Aquí pide
 * confirmar "¿Pagar la cuota N?", deja claro el monto y que el pago es simulado, y nunca pide datos de
 * tarjeta ni de cuenta.
 *
 * Estados:
 *  - normal: "Cancelar" y "Pagar cuota";
 *  - `enviando`: el botón de pago queda ocupado y "Cancelar" deshabilitado mientras viaja la petición; además
 *    el diálogo no se puede cerrar de ninguna forma (Escape, clic en el fondo o "Cancelar") gracias a la entrada
 *    local `zPreventClose` del alert-dialog de Zard (ver el README de `shared/components`);
 *  - `error`: tras un fallo de conexión se muestra el mensaje dentro del diálogo y el botón pasa a "Reintentar
 *    pago". El contenedor reenvía la misma llave de idempotencia, de modo que el reintento no duplica el pago.
 *
 * Dos modos, según la pasarela activa en cartera (`pasarela`):
 *  - `simulada` (por defecto): el texto y el botón de siempre; el pago se registra directamente;
 *  - `openpay`: explica que se llevará al cliente a la página de pago segura de Openpay, donde elige cómo pagar
 *    (tarjeta crédito o débito, PSE desde una cuenta de ahorros o corriente, o efectivo en una tienda), que
 *    CrediYa nunca pide datos de tarjeta ni de cuenta, que es el ambiente de pruebas (no se cobra dinero real) y
 *    que Openpay Colombia solo acepta pesos enteros: si la cuota tiene centavos, el cobro se redondea hacia arriba
 *    y se muestra junto al valor de la cuota. En este modo el botón dice "Continuar a Openpay" y, si algo falla,
 *    `error` se muestra aquí y el botón permite reintentar.
 *
 * Si ya hay un pago en curso para la cuota (por ejemplo, una referencia para pagar en efectivo), el contenedor
 * pasa su texto en `enCurso`: el diálogo lo muestra como un aviso informativo ("Ya tiene un pago en curso"), no
 * ofrece reintentar un pago que no puede hacerse y su única acción es "Cerrar".
 *
 * `abierto` es un `model()`: el contenedor lo enlaza con `[(abierto)]` y el diálogo lo pone en `false` al
 * cancelar o al pulsar Escape (equivale a un par `value` / `onChange` en React).
 */
@Component({
  selector: 'app-pago-dialogo',
  imports: [DineroPipe, ZardAlertComponent, ZardButtonComponent, ...ZardAlertDialogImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-alert-dialog [(zVisible)]="abierto" [zPreventClose]="enviando()">
      <z-alert-dialog-header>
        <z-alert-dialog-title>¿Pagar la cuota {{ numero() }}?</z-alert-dialog-title>
        @if (esOpenpay()) {
          <z-alert-dialog-description>
            Lo llevaremos a la página de pago segura de Openpay para que usted pague la cuota
            {{ numero() }}. Allí elige cómo pagar: con tarjeta (crédito o débito), con PSE (cuenta de
            ahorros o corriente) o en efectivo en una tienda. CrediYa nunca le pide datos de tarjeta
            ni de cuenta. Es el ambiente de pruebas de Openpay: no se cobra dinero real.
          </z-alert-dialog-description>
        } @else {
          <z-alert-dialog-description>
            Se registrará el pago de
            <strong class="cifras text-foreground">{{ valor() | dinero }}</strong>
            de la cuota {{ numero() }}. Es un pago simulado: no se solicitan datos de tarjeta ni de
            cuenta bancaria.
          </z-alert-dialog-description>
        }
      </z-alert-dialog-header>

      @if (esOpenpay()) {
        <dl class="grid gap-1 text-sm" data-testid="desglose-openpay">
          <div class="flex justify-between gap-4">
            <dt class="text-muted-foreground">Valor de la cuota</dt>
            <dd class="cifras font-medium">{{ valor() | dinero }}</dd>
          </div>
          <div class="flex justify-between gap-4">
            <dt class="text-muted-foreground">Se cobrará en Openpay</dt>
            <dd class="cifras font-semibold" data-testid="valor-a-cobrar">
              {{ valorCobrado() | dinero }}
            </dd>
          </div>
        </dl>
        @if (hayRedondeo()) {
          <p class="text-sm text-muted-foreground" data-testid="aviso-redondeo">
            Openpay Colombia solo acepta pesos enteros, por eso el cobro se redondea hacia arriba. Su
            cuota se registra con su valor exacto.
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
          [disabled]="enviando()"
        >
          {{ enCurso() ? 'Cerrar' : 'Cancelar' }}
        </button>
        @if (!enCurso()) {
          <button
            type="button"
            z-button
            class="h-10"
            [zLoading]="enviando()"
            [attr.aria-busy]="enviando()"
            (click)="confirmar.emit()"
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

  /** Pasarela activa; con `openpay` el diálogo explica la página de pago de Openpay y sus opciones. */
  readonly pasarela = input<Pasarela>(PASARELA.SIMULADA);

  protected readonly esOpenpay = computed(() => this.pasarela() === PASARELA.OPENPAY);
  /** Lo que Openpay cobrará: el valor de la cuota redondeado hacia arriba a pesos enteros. */
  protected readonly valorCobrado = computed(() => valorACobrar(this.valor()));
  /** `true` si la cuota tiene centavos y por lo tanto el cobro difiere de su valor. */
  protected readonly hayRedondeo = computed(() => this.valorCobrado() !== this.valor());
  protected readonly textoDelBoton = computed(() => {
    if (this.esOpenpay()) {
      return this.error() ? 'Reintentar' : 'Continuar a Openpay';
    }
    return this.error() ? 'Reintentar pago' : 'Pagar cuota';
  });

  /** El cliente confirmó el pago (o pidió reintentarlo). */
  readonly confirmar = output<void>();
}
