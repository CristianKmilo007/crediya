import { inject, Injectable } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { RouterStateSnapshot, TitleStrategy } from '@angular/router';

/**
 * Estrategia de título del documento: "<título de la ruta> · CrediYa".
 *
 * Angular ya cambia el `<title>` con la propiedad `title` de cada ruta; esta clase solo agrega el
 * sufijo de la marca. Cambiar el título en cada navegación es parte de la accesibilidad: los lectores
 * de pantalla lo anuncian al llegar a una página nueva.
 */
@Injectable({ providedIn: 'root' })
export class TituloPaginaStrategy extends TitleStrategy {
  private readonly title = inject(Title);

  override updateTitle(snapshot: RouterStateSnapshot): void {
    const titulo = this.buildTitle(snapshot);
    this.title.setTitle(titulo ? `${titulo} · CrediYa` : 'CrediYa');
  }
}
