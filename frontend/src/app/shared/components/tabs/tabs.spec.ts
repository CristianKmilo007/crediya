import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ZardTabComponent, ZardTabGroupComponent } from './tabs.component';

@Component({
  imports: [ZardTabGroupComponent, ZardTabComponent],
  template: `
    <z-tab-group>
      <z-tab label="Primera"><p>Uno</p></z-tab>
      <z-tab label="Segunda"><p>Dos</p></z-tab>
    </z-tab-group>
  `,
})
class Anfitrion {}

describe('ZardTabGroupComponent (foco por teclado)', () => {
  function pintar(): HTMLElement {
    const fixture = TestBed.createComponent(Anfitrion);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('cada pestaña lleva el foco visible: anillo, borde y elevación para que la vecina no lo tape', () => {
    const botones = [...pintar().querySelectorAll<HTMLButtonElement>('[role=tab]')];

    expect(botones).toHaveLength(2);
    botones.forEach((boton) => {
      const clases = boton.classList;
      expect(clases).toContain('focus-visible:z-10');
      expect(clases).toContain('focus-visible:ring-[3px]');
      expect(clases).toContain('focus-visible:border-ring');
      expect(clases).toContain('focus-visible:ring-ring/50');
    });
  });

  it('solo la pestaña activa entra en el orden de tabulación (roving tabindex)', () => {
    const botones = [...pintar().querySelectorAll<HTMLButtonElement>('[role=tab]')];

    expect(botones.map((b) => b.getAttribute('tabindex'))).toEqual(['0', '-1']);
    expect(botones[0].getAttribute('aria-selected')).toBe('true');
  });
});
