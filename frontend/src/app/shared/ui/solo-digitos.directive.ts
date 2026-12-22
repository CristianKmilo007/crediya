import { Directive, ElementRef, inject } from '@angular/core';

/** Quita de un texto todo lo que no sea un dígito. */
function soloDigitos(texto: string): string {
  return texto.replace(/\D/g, '');
}

/**
 * Campo que solo recibe números: `<input type="text" inputmode="numeric" appSoloDigitos />`.
 *
 * Las letras, los signos, los puntos y los espacios se quitan apenas se escriben o se pegan, antes de que se
 * vean: "1.500.000" queda como `1500000`.
 *
 * Por qué no basta con `type="number"`: el navegador deja escribir `e`, `+`, `-` y `.` (sirven para `1e5` o
 * `-3.2`) y, mientras el texto no sea un número, entrega `''` sin decir qué se escribió.
 *
 * Equivalente en React: un `onChange` que limpia el texto antes de guardarlo en el estado.
 */
@Directive({ selector: 'input[appSoloDigitos]' })
export class SoloDigitosDirective {
  private readonly campo = inject<ElementRef<HTMLInputElement>>(ElementRef).nativeElement;

  constructor() {
    // `capture: true` lo hace correr primero: Zard UI y el formulario ya leen el texto limpio.
    this.campo.addEventListener('input', (evento) => this.limpiar(evento as InputEvent), {
      capture: true,
    });
  }

  private limpiar(evento: InputEvent): void {
    const texto = this.campo.value;
    // Al pegar "$1.500.000,00" los decimales se descartan: unidos al resto darían un monto cien veces mayor.
    // Al teclear no se aplica, porque el punto y la coma se quitan uno por uno y se perdería un dígito.
    const tecleado =
      evento.inputType === 'insertText' || evento.inputType === 'insertCompositionText';
    const limpio = soloDigitos(tecleado ? texto : texto.replace(/[.,]\d{1,2}(?=\D*$)/, ''));
    if (limpio === texto) {
      return;
    }
    // Cambiar `value` manda el cursor al final: se devuelve a su sitio, contando solo los dígitos.
    const cursor = soloDigitos(texto.slice(0, this.campo.selectionStart ?? texto.length)).length;
    this.campo.value = limpio;
    this.campo.setSelectionRange(cursor, cursor);
  }
}
