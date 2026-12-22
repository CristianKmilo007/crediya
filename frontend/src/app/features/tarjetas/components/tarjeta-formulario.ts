import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChild,
} from '@angular/core';

import { ZardButtonComponent } from '@/shared/components/button';
import { ZardFieldImports } from '@/shared/components/field';
import { inputVariants } from '@/shared/components/input';

/** `id` del formulario: Openpay.js lo recibe para leer los campos y para agregar el identificador del dispositivo. */
export const ID_FORMULARIO_TARJETA = 'formulario-tarjeta';

/**
 * Formulario para agregar una tarjeta (presentacional).
 *
 * IMPORTANTE — los datos de la tarjeta no pasan por Angular. Los campos son `<input>` comunes, sin `name`, sin
 * `ngModel` ni controles de formulario reactivo: Openpay.js los lee directo del DOM por su atributo
 * `data-openpay-card` y entrega solo un token. Por eso tampoco se usa el `z-input` de Zard, que copia lo que se
 * escribe a una señal. Este componente nunca lee los valores; solo los borra con `limpiar`.
 *
 * Al enviar, avisa con `guardar`; quien lo usa crea el token y llama a `limpiar`.
 */
@Component({
  selector: 'app-tarjeta-formulario',
  imports: [ZardButtonComponent, ...ZardFieldImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form
      [id]="idFormulario"
      class="flex flex-col gap-4"
      autocomplete="on"
      (submit)="enviar($event)"
    >
      <z-field>
        <label z-field-label for="tarjeta-titular">Nombre del titular</label>
        <input
          #titular
          id="tarjeta-titular"
          type="text"
          [class]="clase"
          data-openpay-card="holder_name"
          autocomplete="cc-name"
          autocapitalize="characters"
          spellcheck="false"
          maxlength="80"
          required
        />
      </z-field>

      <z-field>
        <label z-field-label for="tarjeta-numero">Número de la tarjeta</label>
        <input
          #numero
          id="tarjeta-numero"
          type="text"
          inputmode="numeric"
          [class]="clase + ' cifras'"
          data-openpay-card="card_number"
          autocomplete="cc-number"
          spellcheck="false"
          maxlength="23"
          required
        />
      </z-field>

      <div class="grid grid-cols-3 gap-3">
        <z-field>
          <label z-field-label for="tarjeta-mes">Mes (MM)</label>
          <input
            #mes
            id="tarjeta-mes"
            type="text"
            inputmode="numeric"
            placeholder="MM"
            [class]="clase + ' cifras'"
            data-openpay-card="expiration_month"
            autocomplete="cc-exp-month"
            spellcheck="false"
            maxlength="2"
            required
          />
        </z-field>
        <z-field>
          <label z-field-label for="tarjeta-anio">Año (AA)</label>
          <input
            #anio
            id="tarjeta-anio"
            type="text"
            inputmode="numeric"
            placeholder="AA"
            [class]="clase + ' cifras'"
            data-openpay-card="expiration_year"
            autocomplete="cc-exp-year"
            spellcheck="false"
            maxlength="2"
            required
          />
        </z-field>
        <z-field>
          <label z-field-label for="tarjeta-cvv">Código (CVV)</label>
          <input
            #cvv
            id="tarjeta-cvv"
            type="text"
            inputmode="numeric"
            [class]="clase + ' cifras'"
            data-openpay-card="cvv2"
            autocomplete="cc-csc"
            spellcheck="false"
            maxlength="4"
            required
          />
        </z-field>
      </div>

      <button
        z-button
        type="submit"
        class="h-11"
        [zLoading]="guardando()"
        [zDisabled]="guardando() || deshabilitado()"
        [attr.aria-busy]="guardando()"
      >
        Guardar tarjeta
      </button>
    </form>
  `,
})
export class TarjetaFormularioComponent {
  /** `true` mientras se crea el token y se guarda la tarjeta: el botón queda ocupado. */
  readonly guardando = input(false);
  /** `true` mientras Openpay.js todavía no está listo. */
  readonly deshabilitado = input(false);

  /** El cliente envió el formulario (los datos siguen solo en los campos). */
  readonly guardar = output<void>();

  protected readonly idFormulario = ID_FORMULARIO_TARJETA;
  /** Mismas clases que el `z-input` de Zard, con la altura de los demás formularios. */
  protected readonly clase = inputVariants() + ' h-11';

  private readonly titular = viewChild.required<ElementRef<HTMLInputElement>>('titular');
  private readonly numero = viewChild.required<ElementRef<HTMLInputElement>>('numero');
  private readonly mes = viewChild.required<ElementRef<HTMLInputElement>>('mes');
  private readonly anio = viewChild.required<ElementRef<HTMLInputElement>>('anio');
  private readonly cvv = viewChild.required<ElementRef<HTMLInputElement>>('cvv');

  /**
   * Borra el número y el CVV; con `todo` borra también el titular y el vencimiento (tras guardar con éxito).
   * Se llama después de cada intento, salga bien o mal, para que el número no se quede en la pantalla.
   */
  limpiar(todo = false): void {
    this.numero().nativeElement.value = '';
    this.cvv().nativeElement.value = '';
    if (todo) {
      this.titular().nativeElement.value = '';
      this.mes().nativeElement.value = '';
      this.anio().nativeElement.value = '';
    }
  }

  protected enviar(evento: Event): void {
    // Sin esto el navegador recargaría la página con los datos de la tarjeta en la dirección.
    evento.preventDefault();
    if (!this.guardando() && !this.deshabilitado()) {
      this.guardar.emit();
    }
  }
}
