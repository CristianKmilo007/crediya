import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ZardSidebarImports } from '@/shared/components/sidebar';
import { ZardSidebarService } from '@/shared/components/sidebar/sidebar.service';

/**
 * Anfitrión de prueba: un proveedor de barra lateral que siempre está montado, con la barra (`z-sidebar`)
 * solo cuando hay sesión, igual que el layout de la aplicación.
 */
@Component({
  imports: [...ZardSidebarImports],
  template: `
    <z-sidebar-provider [zDefaultOpen]="true">
      @if (conBarra()) {
        <z-sidebar><z-sidebar-content>menú</z-sidebar-content></z-sidebar>
      }
      <z-sidebar-inset>
        <input id="campo" />
        <div id="editable" contenteditable="true"><span id="interior">texto</span></div>
        <div id="solo-texto" contenteditable="plaintext-only"><span id="interior-plano">x</span></div>
        <div id="caja" role="textbox" tabindex="0"><span id="interior-caja">x</span></div>
        <select id="lista"><option>a</option></select>
        <textarea id="area"></textarea>
        <div id="no-editable" contenteditable="false"><span id="interior-no">x</span></div>
        <p id="texto">contenido</p>
      </z-sidebar-inset>
    </z-sidebar-provider>
  `,
})
class AnfitrionPrueba {
  readonly conBarra = signal(true);
}

/** Atajo Ctrl+B de la barra lateral: solo actúa con una barra presente y fuera de los campos de texto. */
describe('Atajo Ctrl+B de la barra lateral', () => {
  function montar(conBarra: boolean) {
    const fixture = TestBed.createComponent(AnfitrionPrueba);
    fixture.componentInstance.conBarra.set(conBarra);
    fixture.detectChanges();
    const servicio = fixture.debugElement.children[0].injector.get(ZardSidebarService);
    return { fixture, servicio, raiz: fixture.nativeElement as HTMLElement };
  }

  /** Dispara Ctrl+B desde `origen` y devuelve el evento para ver si se canceló. */
  function pulsarCtrlB(origen: Element): KeyboardEvent {
    const evento = new KeyboardEvent('keydown', {
      key: 'b',
      ctrlKey: true,
      bubbles: true,
      cancelable: true,
    });
    origen.dispatchEvent(evento);
    return evento;
  }

  it('con barra lateral alterna el menú y cancela el atajo del navegador', () => {
    const { servicio, raiz } = montar(true);
    expect(servicio.open()).toBe(true);

    const evento = pulsarCtrlB(raiz.querySelector('#texto')!);

    expect(servicio.open()).toBe(false);
    expect(evento.defaultPrevented).toBe(true);
  });

  it('sin barra lateral (páginas públicas) no hace nada y deja el atajo al navegador', () => {
    const { servicio, raiz } = montar(false);

    const evento = pulsarCtrlB(raiz.querySelector('#texto')!);

    expect(servicio.open()).toBe(true);
    expect(evento.defaultPrevented).toBe(false);
  });

  it('dentro de un input no actúa aunque haya barra lateral', () => {
    const { servicio, raiz } = montar(true);

    const evento = pulsarCtrlB(raiz.querySelector('#campo')!);

    expect(servicio.open()).toBe(true);
    expect(evento.defaultPrevented).toBe(false);
  });

  it('dentro de un elemento contenteditable (o un hijo suyo) no actúa', () => {
    const { servicio, raiz } = montar(true);

    const evento = pulsarCtrlB(raiz.querySelector('#interior')!);

    expect(servicio.open()).toBe(true);
    expect(evento.defaultPrevented).toBe(false);
  });

  it.each([
    '#area', // textarea
    '#lista', // select
    '#solo-texto', // contenteditable="plaintext-only"
    '#interior-plano', // hijo de un plaintext-only
    '#caja', // role="textbox"
    '#interior-caja', // hijo de un role="textbox"
  ])('en %s (un destino editable) no actúa', (selector) => {
    const { servicio, raiz } = montar(true);

    const evento = pulsarCtrlB(raiz.querySelector(selector)!);

    expect(servicio.open()).toBe(true);
    expect(evento.defaultPrevented).toBe(false);
  });

  it('un contenteditable="false" no cuenta como editable: el atajo sí actúa', () => {
    const { servicio, raiz } = montar(true);

    const evento = pulsarCtrlB(raiz.querySelector('#interior-no')!);

    expect(servicio.open()).toBe(false);
    expect(evento.defaultPrevented).toBe(true);
  });
});
