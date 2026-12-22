import { Directive, ElementRef, inject } from '@angular/core';

import { separarMiles } from './dinero.pipe';

/** Quita de un texto todo lo que no sea un dígito. */
function soloDigitos(texto: string): string {
  return texto.replace(/\D/g, '');
}

/** Texto de un campo con puntos de miles → número: `2.500.000` → `2500000`; `null` si no tiene dígitos. */
export function aNumero(texto: string): number | null {
  const digitos = soloDigitos(texto);
  return digitos === '' ? null : Number(digitos);
}

/** Número entero → texto para el campo: `2500000` → `2.500.000` (`null` lo deja vacío). */
export function aTexto(numero: number | null): string {
  return numero === null ? '' : separarMiles(String(numero));
}

/** Posición de `texto` que deja esa cantidad de dígitos a la izquierda. */
function posicionTras(cantidad: number, texto: string): number {
  let posicion = 0;
  for (let vistos = 0; vistos < cantidad && posicion < texto.length; posicion++) {
    if (texto[posicion] !== '.') {
      vistos++;
    }
  }
  return posicion;
}

/**
 * Campo de números enteros: `<input type="text" inputmode="numeric" appNumeroConMiles />`.
 *
 * Solo recibe dígitos: las letras y los signos se quitan antes de que se vean. Además pone los puntos de miles
 * mientras se escribe. No son un adorno: si alguien agrega centavos ("2500000,50"), el campo muestra
 * `250.000.050` y el error salta a la vista. El valor del campo es ese texto; el número sale de `aNumero()`.
 *
 * Por qué no basta con `type="number"`: el navegador deja escribir `e`, `+`, `-` y `.` (sirven para `1e5` o
 * `-3.2`), no admite puntos de miles y, mientras el texto no sea un número, entrega `''`.
 *
 * Equivalente en React: un `onChange` que da formato al texto antes de guardarlo en el estado.
 */
@Directive({ selector: 'input[appNumeroConMiles]' })
export class NumeroConMilesDirective {
  private readonly campo = inject<ElementRef<HTMLInputElement>>(ElementRef).nativeElement;

  constructor() {
    // `capture: true` lo hace correr primero: Zard UI y el formulario ya leen el texto con formato.
    this.campo.addEventListener('input', (evento) => this.darFormato(evento as InputEvent), {
      capture: true,
    });
  }

  private darFormato(evento: InputEvent): void {
    const texto = this.campo.value;
    // Al pegar "$1.500.000,00" los decimales se descartan: unidos al resto darían un monto cien veces mayor. Solo
    // al pegar o autocompletar (que no trae tipo): al borrar un dígito, "1.500.00" no lleva decimales.
    const pegado = !evento.inputType || /^insertFrom(Paste|Drop)$/.test(evento.inputType);
    const digitos = soloDigitos(pegado ? texto.replace(/[.,]\d{1,2}(?=\D*$)/, '') : texto);
    const listo = separarMiles(digitos.replace(/^0+(?=\d)/, ''));
    if (listo === texto) {
      return;
    }
    // Cambiar `value` manda el cursor al final: se devuelve a su sitio, contando solo los dígitos.
    const antes = soloDigitos(texto.slice(0, this.campo.selectionStart ?? texto.length)).length;
    let cursor = posicionTras(antes, listo);
    // Suprimir junto a un punto solo borraría el punto, que vuelve a aparecer: se salta para poder avanzar.
    if (evento.inputType === 'deleteContentForward' && listo[cursor] === '.') {
      cursor++;
    }
    this.campo.value = listo;
    this.campo.setSelectionRange(cursor, cursor);
  }
}
