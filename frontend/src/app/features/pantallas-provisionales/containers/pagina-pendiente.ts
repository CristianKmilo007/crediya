import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { ZardEmptyComponent } from '@/shared/components/empty';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

/**
 * Pantalla provisional de las secciones que aún no se construyen (solicitudes, créditos, notificaciones,
 * bandeja del analista). Existe para que las rutas, los guards y el menú ya funcionen de punta a punta;
 * cada tarea posterior reemplaza la ruta por su pantalla real.
 *
 * `titulo` llega desde `data` de la ruta gracias a `withComponentInputBinding()`.
 */
@Component({
  selector: 'app-pagina-pendiente',
  imports: [EncabezadoPaginaComponent, ZardEmptyComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina [titulo]="titulo()" />
    <z-empty zTitle="Próximamente" zDescription="Esta sección estará disponible pronto." />
  `,
})
export class PaginaPendiente {
  readonly titulo = input('Sección');
}
