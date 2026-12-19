import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Cupón de pago: el elemento distintivo de CrediYa. Un recibo con borde perforado: dos muescas
 * semicirculares a los lados de una línea punteada dorada separan el cuerpo (el resultado) del talón
 * (acciones o datos secundarios).
 *
 * En T5a contiene el resultado de la simulación; en la sección de créditos se reutilizará como talonario
 * de cuotas.
 *
 * Proyección de contenido (equivalente a `children` y "slots" con nombre en React):
 *  - `[cupon-cabecera]`: título del cupón, arriba del cuerpo;
 *  - contenido sin etiqueta: el cuerpo;
 *  - `[cupon-talon]`: la parte inferior, bajo la perforación (se omite si no se proyecta nada).
 *
 * Por qué máscaras CSS y no bordes: las muescas son recortes reales (`mask`), así que se ve el fondo
 * de la página a través de ellas y la sombra sigue la forma recortada.
 */
@Component({
  selector: 'app-cupon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block' },
  styles: `
    .cupon {
      --radio-muesca: 11px;
      filter: drop-shadow(0 0 0.6px #7f9087) drop-shadow(0 8px 18px rgb(16 35 28 / 0.1));
    }
    /* El cuerpo pierde las dos esquinas inferiores; el talón, las superiores: juntos forman la perforación. */
    .cupon-cuerpo {
      mask:
        radial-gradient(circle var(--radio-muesca) at 0 100%, #0000 98%, #000) left / 51% 100%
          no-repeat,
        radial-gradient(circle var(--radio-muesca) at 100% 100%, #0000 98%, #000) right / 51% 100%
          no-repeat;
    }
    .cupon-talon {
      mask:
        radial-gradient(circle var(--radio-muesca) at 0 0, #0000 98%, #000) left / 51% 100%
          no-repeat,
        radial-gradient(circle var(--radio-muesca) at 100% 0, #0000 98%, #000) right / 51% 100%
          no-repeat;
    }
    .perforacion {
      border-top: 2px dashed var(--oro);
    }
  `,
  template: `
    <div class="cupon">
      <div class="cupon-cuerpo rounded-t-xl bg-card px-5 pb-6 pt-5 sm:px-7">
        <div class="mb-4 border-b border-border pb-3">
          <ng-content select="[cupon-cabecera]" />
        </div>
        <ng-content />
      </div>
      <div class="cupon-talon relative rounded-b-xl bg-card px-5 pb-5 pt-6 sm:px-7">
        <div class="perforacion absolute inset-x-6 top-0" aria-hidden="true"></div>
        <ng-content select="[cupon-talon]" />
      </div>
    </div>
  `,
})
export class CuponComponent {}
