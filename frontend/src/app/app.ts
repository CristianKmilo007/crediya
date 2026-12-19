import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { ZardSonnerComponent } from '@/shared/components/sonner';

/**
 * Componente raíz: solo aloja el `<router-outlet>` (donde el router dibuja el `ShellComponent`) y el
 * contenedor de avisos (toasts) de Zard, que debe existir una vez en toda la aplicación.
 */
@Component({
  selector: 'app-root',
  imports: [RouterOutlet, ZardSonnerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <router-outlet />
    <z-sonner position="bottom-right" />
  `,
})
export class App {}
