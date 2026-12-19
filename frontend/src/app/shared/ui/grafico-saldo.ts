import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { formatearDinero, formatearMillones } from './dinero.pipe';

/** Un punto de la serie: el saldo pendiente después de pagar la cuota `mes` (el mes 0 es el desembolso). */
export interface PuntoSaldo {
  mes: number;
  saldo: number;
}

/** Etiqueta del eje vertical y su posición (en %, 0 = arriba). */
interface MarcaEje {
  etiqueta: string;
  arriba: number;
}

/**
 * Gráfico de área del saldo pendiente a lo largo del plazo, dibujado con SVG propio.
 *
 * Por qué no el componente `chart` de Zard: está construido sobre Apache ECharts, una dependencia de
 * cientos de kilobytes para dibujar una sola curva. Un SVG de unas pocas líneas pesa lo mismo que su
 * código y se adapta mejor al diseño.
 *
 * Detalles de implementación:
 *  - La curva se dibuja en un sistema de coordenadas 0–100 que el navegador estira al tamaño real
 *    (`preserveAspectRatio="none"` + `vector-effect`, para que el grosor de la línea no se deforme).
 *  - Los textos de los ejes son HTML encima del SVG: así conservan su tamaño legible en pantallas de 360 px
 *    (dentro de un SVG escalado se encogerían).
 *  - El gráfico tiene una descripción textual (`aria-label`); la misma información está en la tabla,
 *    a la que se cambia con el selector Tabla/Gráfico.
 *
 * Es presentacional: solo recibe datos por `input()`.
 */
@Component({
  selector: 'app-grafico-saldo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure class="m-0">
      <div class="grid grid-cols-[auto_1fr] gap-x-2">
        <div class="relative h-56 w-16 text-xs text-muted-foreground" aria-hidden="true">
          @for (marca of marcas(); track marca.arriba) {
            <span
              class="cifras absolute right-0 -translate-y-1/2 whitespace-nowrap"
              [style.top.%]="marca.arriba"
            >
              {{ marca.etiqueta }}
            </span>
          }
        </div>
        <div class="relative h-56">
          <svg
            class="size-full overflow-visible"
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            role="img"
            [attr.aria-label]="descripcion()"
          >
            @for (marca of marcas(); track marca.arriba) {
              <line
                x1="0"
                x2="100"
                [attr.y1]="marca.arriba"
                [attr.y2]="marca.arriba"
                stroke="var(--border)"
                stroke-width="1"
                vector-effect="non-scaling-stroke"
              />
            }
            <path [attr.d]="areaTrazada()" fill="var(--hoja)" fill-opacity="0.9" />
            <path
              [attr.d]="lineaTrazada()"
              fill="none"
              stroke="var(--cafetal)"
              stroke-width="2.5"
              stroke-linejoin="round"
              vector-effect="non-scaling-stroke"
            />
          </svg>
        </div>
        <span></span>
        <div
          class="cifras mt-1 flex justify-between text-xs text-muted-foreground"
          aria-hidden="true"
        >
          <span>Mes 0</span>
          <span>Mes {{ mitad() }}</span>
          <span>Mes {{ plazo() }}</span>
        </div>
      </div>
      <figcaption class="mt-2 text-sm text-muted-foreground">{{ leyenda() }}</figcaption>
    </figure>
  `,
})
export class GraficoSaldoComponent {
  /** Serie ordenada por mes, del 0 al plazo. */
  readonly puntos = input.required<readonly PuntoSaldo[]>();
  /** Texto bajo el gráfico, p. ej. "Saldo pendiente mes a mes (estimado)". */
  readonly leyenda = input<string>('Saldo pendiente mes a mes (estimado)');

  protected readonly plazo = computed(() => this.puntos().at(-1)?.mes ?? 0);
  protected readonly mitad = computed(() => Math.round(this.plazo() / 2));
  private readonly saldoInicial = computed(() => this.puntos().at(0)?.saldo ?? 0);

  protected readonly marcas = computed<MarcaEje[]>(() =>
    [1, 0.75, 0.5, 0.25, 0].map((fraccion) => ({
      etiqueta: formatearMillones(this.saldoInicial() * fraccion),
      arriba: (1 - fraccion) * 100,
    })),
  );

  /** Puntos de la curva en coordenadas 0–100 (x: avance del plazo; y: 0 = saldo inicial, 100 = saldo cero). */
  private readonly coordenadas = computed(() => {
    const plazo = this.plazo() || 1;
    const inicial = this.saldoInicial() || 1;
    return this.puntos().map((p) => ({
      x: (p.mes / plazo) * 100,
      y: (1 - p.saldo / inicial) * 100,
    }));
  });

  protected readonly lineaTrazada = computed(() =>
    this.coordenadas()
      .map((c, i) => `${i === 0 ? 'M' : 'L'}${c.x.toFixed(2)} ${c.y.toFixed(2)}`)
      .join(' '),
  );

  /** Área bajo la curva: la línea más el cierre hasta el eje inferior. */
  protected readonly areaTrazada = computed(() => {
    const linea = this.lineaTrazada();
    return linea ? `${linea} L100 100 L0 100 Z` : '';
  });

  protected readonly descripcion = computed(() => {
    const puntos = this.puntos();
    if (puntos.length === 0) {
      return 'Sin datos';
    }
    return (
      `Gráfico del saldo pendiente: comienza en ${formatearDinero(this.saldoInicial())} ` +
      `y baja hasta cero en el mes ${this.plazo()}.`
    );
  });
}
