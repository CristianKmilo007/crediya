import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ZardButtonComponent } from './button.component';

/** Anfitrión con un botón de cada tipo de host que acepta el selector de `ZardButtonComponent`. */
@Component({
  imports: [ZardButtonComponent],
  template: `
    <button z-button id="nativo" type="button">Nativo</button>
    <button z-button id="nativo-deshabilitado" type="button" zDisabled>Deshabilitado</button>
    <a z-button id="enlace" href="/destino">Enlace</a>
    <z-button id="etiqueta">Etiqueta</z-button>
    <a href="/otro" id="envoltura"><z-button id="dentro">Dentro de un enlace</z-button></a>
  `,
})
class Anfitrion {}

describe('ZardButtonComponent (rol del host)', () => {
  function pintar(): HTMLElement {
    const fixture = TestBed.createComponent(Anfitrion);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const elemento = (raiz: HTMLElement, id: string) => raiz.querySelector<HTMLElement>(`#${id}`)!;

  it('un <button> nativo no recibe role ni tabindex: ya es un botón enfocable', () => {
    const boton = elemento(pintar(), 'nativo');
    expect(boton.hasAttribute('role')).toBe(false);
    expect(boton.hasAttribute('tabindex')).toBe(false);
  });

  it('un <a> conserva su rol de enlace: no se convierte en role="button" ni recibe tabindex', () => {
    const enlace = elemento(pintar(), 'enlace');
    expect(enlace.hasAttribute('role')).toBe(false);
    expect(enlace.hasAttribute('tabindex')).toBe(false);
    expect(enlace.getAttribute('href')).toBe('/destino');
  });

  it('un <z-button> sí necesita role="button" y tabindex="0"', () => {
    const etiqueta = elemento(pintar(), 'etiqueta');
    expect(etiqueta.getAttribute('role')).toBe('button');
    expect(etiqueta.getAttribute('tabindex')).toBe('0');
  });

  it('un <z-button> dentro de un enlace no recibe role ni tabindex (el enlace ya es el control)', () => {
    const dentro = elemento(pintar(), 'dentro');
    expect(dentro.hasAttribute('role')).toBe(false);
    expect(dentro.hasAttribute('tabindex')).toBe(false);
  });

  it('el estado deshabilitado de un <button> sigue funcionando', () => {
    const boton = elemento(pintar(), 'nativo-deshabilitado');
    expect(boton.hasAttribute('disabled')).toBe(true);
    expect(boton.hasAttribute('role')).toBe(false);
  });
});
