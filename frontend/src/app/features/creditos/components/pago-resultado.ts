import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { NgIcon, provideIcons } from '@ng-icons/core';
import {
  lucideCheck,
  lucideHourglass,
  lucideLoaderCircle,
  lucideTriangleAlert,
  lucideX,
} from '@ng-icons/lucide';

import { esUrlHttps } from '@/core/navegador';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { CuponComponent } from '@/shared/ui/cupon';
import { DineroPipe } from '@/shared/ui/dinero.pipe';

import { PagoEnLinea } from '../models/credito.model';

/**
 * Qué muestra la pantalla de retorno de Openpay. El contenedor lo deduce de la respuesta de cartera:
 *
 *  - `confirmando`: todavía no hay respuesta;
 *  - `aprobado`, `procesando`, `rechazado`, `fallido`: el `estado` del intento (`PENDIENTE` es `procesando`);
 *  - `no-encontrado`: 404, el intento no existe o es de otro cliente;
 *  - `sin-pasarela`: 503 `PASARELA_NO_DISPONIBLE`, cartera no pudo hablar con Openpay (no cambió nada y se
 *    puede repetir);
 *  - `sin-conexion`: cualquier otro fallo de conexión (sin red, `SIN_CONEXION`, 502, 503 o 504): el problema es el
 *    servidor y no se culpa a Openpay; se puede verificar de nuevo;
 *  - `deshabilitado`: 409, el pago en línea está apagado (pasarela simulada); se muestra el mensaje de la API;
 *  - `error`: cualquier otro error; se muestra su mensaje y se puede verificar de nuevo.
 */
export type VistaPago =
  | 'confirmando'
  | 'aprobado'
  | 'procesando'
  | 'rechazado'
  | 'fallido'
  | 'no-encontrado'
  | 'sin-pasarela'
  | 'sin-conexion'
  | 'deshabilitado'
  | 'error';

/** Lo que el talón del cupón ofrece hacer. */
type AccionPago =
  /** Aún no hay respuesta: el hueco del botón. */
  | 'cargar'
  /** La página consulta sola: solo se pide esperar. */
  | 'esperar'
  /** "Verificar de nuevo" (y volver a la página de pago, si sigue abierta). */
  | 'verificar'
  /** Ir al crédito de este pago. */
  | 'credito'
  /** Ir a la lista de créditos: no se conoce el crédito o no se puede pagar en línea. */
  | 'creditos';

/** Color del disco del icono: verde si se pagó, rojo si no se pagó y gris si el resultado aún no se conoce. */
type TonoPago = 'exito' | 'rechazo' | 'neutro';

/** Lo que cambia de una vista a otra; el cupón que las contiene es siempre el mismo. */
interface PresentacionPago {
  /** El resultado en una frase corta, sin punto final. */
  readonly titulo: string;
  readonly icono: string;
  readonly tono: TonoPago;
  readonly accion: AccionPago;
  /** Qué puede hacer el cliente, cuando el título y el botón no lo dicen solos. */
  readonly ayuda?: string;
}

/**
 * La presentación de cada vista. `procesando` tiene dos: con la página de pago abierta y, como `en-curso`, sin ella
 * (por ejemplo, efectivo en una tienda).
 */
const PRESENTACIONES: Record<VistaPago | 'en-curso', PresentacionPago> = {
  confirmando: {
    titulo: 'Confirmando su pago…',
    icono: 'lucideLoaderCircle',
    tono: 'neutro',
    accion: 'cargar',
  },
  aprobado: {
    titulo: 'Su pago fue aprobado',
    icono: 'lucideCheck',
    tono: 'exito',
    accion: 'credito',
  },
  procesando: {
    titulo: 'Su pago todavía no se completó',
    icono: 'lucideHourglass',
    tono: 'neutro',
    accion: 'verificar',
  },
  'en-curso': {
    titulo: 'Su pago está en curso',
    icono: 'lucideHourglass',
    tono: 'neutro',
    accion: 'verificar',
  },
  rechazado: {
    titulo: 'El pago no fue aprobado',
    icono: 'lucideX',
    tono: 'rechazo',
    accion: 'credito',
    ayuda: 'Si la cuota sigue pendiente, puede intentar el pago de nuevo desde el crédito.',
  },
  fallido: {
    titulo: 'No se pudo completar el pago',
    icono: 'lucideX',
    tono: 'rechazo',
    accion: 'credito',
  },
  'no-encontrado': {
    titulo: 'No encontramos ese intento de pago',
    icono: 'lucideTriangleAlert',
    tono: 'neutro',
    accion: 'creditos',
    ayuda: 'Puede que el enlace sea incorrecto o que el pago no sea suyo.',
  },
  'sin-pasarela': {
    titulo: 'No pudimos comunicarnos con Openpay',
    icono: 'lucideTriangleAlert',
    tono: 'neutro',
    accion: 'verificar',
    ayuda: 'Su pago no se perdió. Intente verificar de nuevo en unos segundos.',
  },
  'sin-conexion': {
    titulo: 'No pudimos comunicarnos con el servidor',
    icono: 'lucideTriangleAlert',
    tono: 'neutro',
    accion: 'verificar',
    ayuda: 'Su pago no se perdió. Intente verificar de nuevo en unos minutos.',
  },
  deshabilitado: {
    titulo: 'El pago en línea no está disponible',
    icono: 'lucideTriangleAlert',
    tono: 'neutro',
    accion: 'creditos',
  },
  error: {
    titulo: 'No pudimos confirmar su pago',
    icono: 'lucideTriangleAlert',
    tono: 'neutro',
    accion: 'verificar',
  },
};

/** Un resultado definitivo llena el disco de color; lo demás queda en gris claro. */
const CLASES_TONO: Record<TonoPago, string> = {
  exito: 'bg-cafetal text-white',
  rechazo: 'bg-cereza text-white',
  neutro: 'bg-muted text-muted-foreground',
};

/** Con la página de pago abierta, cuando la pantalla deja de consultar sola. */
const AYUDA_PAGINA_ABIERTA =
  'La página de pago sigue abierta: puede volver a ella para completar el pago.';
/** Sin página de pago ni aviso de Openpay, cuando la pantalla deja de consultar sola. */
const AYUDA_SIN_RESPUESTA =
  'Aún no tenemos una respuesta definitiva. Puede verificar de nuevo en unos segundos.';

/**
 * Resultado de un pago con Openpay (presentacional): dibuja la vista que le indica el contenedor y emite
 * `verificar` cuando el cliente pide consultar de nuevo. No llama a la API ni conoce los temporizadores.
 *
 * Diseño: todas las vistas son el mismo cupón (`app-cupon`), el que el cliente acaba de pagar en su talonario. Arriba,
 * el resultado, que es el título de la página; en el cuerpo, los datos; en el talón, qué hacer ahora. Lo que cambia de
 * una vista a otra está en `PRESENTACIONES`. Solo el pago aprobado muestra el valor en grande y el sello "Pagada", que
 * entra con la animación `anim-sello`: las demás vistas son sobrias y dejan primero la razón.
 *
 * La vista `procesando` distingue dos casos por `pago.urlPago`: con URL, la página de pago de Openpay sigue abierta
 * ("Su pago todavía no se completó", con el último error de Openpay en `motivo` si lo hay y el enlace "Volver a la
 * página de pago"); sin URL, hay un pago en curso (por ejemplo, efectivo en una tienda): se muestra el `motivo` y no
 * se ofrece volver, porque un segundo pago no está permitido. Mientras la página consulta sola, el talón pide esperar.
 *
 * La vista `rechazado` habla solo de este intento y no afirma que la cuota siga pendiente: pudo pagarse después con
 * otro. Es lo normal cuando el cliente dejó abierta la página de Openpay y pagó con una tarjeta guardada. Por la misma
 * razón, el sello es exclusivo de `aprobado`.
 *
 * Accesibilidad: el cupón es una región `aria-live="polite"` que se marca ocupada (`aria-busy`) mientras se consulta,
 * así un lector de pantalla anuncia el cambio de "confirmando" al resultado. El título de la vista es el `h1` de la
 * página: no hay otro encima, porque las migas ya dicen "Resultado del pago". Los iconos son decorativos.
 */
@Component({
  selector: 'app-pago-resultado',
  imports: [
    RouterLink,
    NgIcon,
    CuponComponent,
    DineroPipe,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardSkeletonComponent,
  ],
  viewProviders: [
    provideIcons({
      lucideCheck,
      lucideHourglass,
      lucideLoaderCircle,
      lucideTriangleAlert,
      lucideX,
    }),
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-cupon
      aria-live="polite"
      aria-atomic="true"
      [attr.aria-busy]="vista() === 'confirmando' || consultando()"
      data-testid="resultado-pago"
    >
      <h1 cupon-cabecera class="flex items-center gap-3 text-xl font-bold text-tinta sm:text-2xl">
        <span [class]="clasesIcono()" aria-hidden="true">
          <ng-icon
            [name]="presentacion().icono"
            size="22"
            strokeWidth="2.5"
            [class.animate-spin]="vista() === 'confirmando'"
          />
        </span>
        <span class="min-w-0 text-balance">{{ presentacion().titulo }}</span>
      </h1>

      @if (vista() === 'confirmando') {
        <!-- El hueco mide lo mismo que el pago aprobado: al llegar la respuesta, el cupón no salta. -->
        <div class="@container" aria-hidden="true">
          <div class="flex flex-col gap-2 @lg:gap-1">
            <z-skeleton class="h-9 w-64 max-w-full @min-[17.5rem]:h-10 @lg:h-12" />
            <z-skeleton class="my-1.5 h-5 w-24 @lg:my-1" />
          </div>
        </div>
      } @else if (vista() === 'aprobado') {
        <!-- Dos disposiciones según el ancho del cupón ("@container"), no de la ventana: en una tableta el menú
             lateral lo angosta aunque la pantalla sea ancha. En un cupón angosto el valor ocupa una fila y el sello
             acompaña al número de la cuota. Desde "@lg" (512 px) el sello va a la derecha de los dos y, si el valor
             es tan largo que no le deja lugar, baja de renglón. "contents" permite que el valor y la cuota sean
             celdas de la cuadrícula en el primer caso y un solo bloque en el segundo. -->
        <div class="@container">
          <div
            class="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2 @lg:flex @lg:flex-wrap @lg:gap-y-3"
          >
            <div class="contents @lg:block">
              <p
                class="cifras col-span-2 text-3xl font-extrabold text-cafetal @min-[17.5rem]:text-4xl @lg:text-5xl"
                style="font-stretch: 108%"
              >
                {{ pago()?.valor | dinero }}
              </p>
              <p class="text-lg @lg:mt-1">Cuota {{ pago()?.numeroCuota }}</p>
            </div>
            <span
              class="sello-pagada ml-auto text-xl"
              data-sello="pagada"
              animate.enter="anim-sello"
              >Pagada</span
            >
          </div>
        </div>
        @if (pago()?.motivo; as aviso) {
          <z-alert
            class="mt-5 border-oro"
            zRole="status"
            zIcon="lucideTriangleAlert"
            zTitle="Tenga en cuenta"
            [zDescription]="aviso"
          />
        }
      } @else {
        <div class="flex flex-col gap-4">
          @if (razon(); as texto) {
            <p class="text-pretty" data-testid="motivo-pago">{{ texto }}</p>
          }
          @if (ayuda(); as texto) {
            <p class="text-pretty text-muted-foreground" data-testid="ayuda-pago">{{ texto }}</p>
          }
          @if (pago(); as intento) {
            <dl
              class="flex flex-wrap items-baseline justify-between gap-x-4"
              data-testid="cuota-pago"
            >
              <dt class="text-muted-foreground">Cuota {{ intento.numeroCuota }}</dt>
              <dd class="cifras text-lg font-bold">{{ intento.valor | dinero }}</dd>
            </dl>
          }
        </div>
      }

      <div cupon-talon class="flex flex-col gap-2">
        @switch (accion()) {
          @case ('cargar') {
            <z-skeleton class="h-11 w-full" aria-hidden="true" />
          }
          @case ('esperar') {
            <p
              class="flex min-h-11 items-center justify-center gap-2 text-sm text-muted-foreground"
            >
              <ng-icon
                name="lucideLoaderCircle"
                class="shrink-0 animate-spin"
                size="16"
                aria-hidden="true"
              />
              Volveremos a consultar en unos segundos. No cierre esta página.
            </p>
          }
          @case ('verificar') {
            <button
              type="button"
              z-button
              class="h-11 w-full text-base"
              [zLoading]="consultando()"
              [zDisabled]="consultando()"
              (click)="verificar.emit()"
            >
              Verificar de nuevo
            </button>
            @if (urlPaginaDePago(); as url) {
              <a z-button zType="outline" class="h-11 w-full text-base" [href]="url">
                Volver a la página de pago
              </a>
            }
          }
          @case ('credito') {
            <a z-button class="h-11 w-full text-base" [routerLink]="rutaCredito()">
              {{ vista() === 'aprobado' ? 'Ver el crédito' : 'Volver al crédito' }}
            </a>
          }
          @case ('creditos') {
            <a z-button class="h-11 w-full text-base" routerLink="/creditos">Ir a Mis créditos</a>
          }
        }
      </div>
    </app-cupon>
  `,
})
export class PagoResultadoComponent {
  /** Qué vista dibujar. */
  readonly vista = input.required<VistaPago>();
  /** El intento devuelto por cartera (vistas de estado del intento). */
  readonly pago = input<PagoEnLinea | null>(null);
  /** Mensaje de la API para las vistas de error. */
  readonly mensaje = input<string | null>(null);
  /** `true` cuando se agotaron las consultas automáticas de un pago pendiente. */
  readonly agotado = input(false);
  /** `true` mientras viaja una consulta: deshabilita "Verificar de nuevo". */
  readonly consultando = input(false);

  /** El cliente pidió consultar el estado de nuevo. */
  readonly verificar = output<void>();

  protected readonly presentacion = computed(() => {
    const vista = this.vista();
    return PRESENTACIONES[vista === 'procesando' && !this.pago()?.urlPago ? 'en-curso' : vista];
  });

  /** El disco del icono: del tamaño de los de las notificaciones, con el tono de la vista. */
  protected readonly clasesIcono = computed(
    () =>
      `flex size-10 shrink-0 items-center justify-center rounded-full ${CLASES_TONO[this.presentacion().tono]}`,
  );

  /** Un pago pendiente no ofrece ninguna acción mientras la página consulta sola. */
  protected readonly accion = computed<AccionPago>(() =>
    this.vista() === 'procesando' && !this.agotado() ? 'esperar' : this.presentacion().accion,
  );

  /** La razón de lo que se muestra: el motivo del intento o, en las vistas de error, el mensaje de la API. */
  protected readonly razon = computed(() => {
    switch (this.vista()) {
      case 'procesando':
      case 'rechazado':
      case 'fallido':
        return this.pago()?.motivo ?? null;
      case 'deshabilitado':
      case 'error':
        return this.mensaje();
      default:
        return null;
    }
  });

  /**
   * La página de pago de Openpay, solo si el pago sigue pendiente y es una dirección `https:` (nunca se enlaza otra
   * cosa).
   */
  protected readonly urlPaginaDePago = computed(() => {
    const url = this.pago()?.urlPago;
    return this.vista() === 'procesando' && esUrlHttps(url) ? url : null;
  });

  /** Qué puede hacer el cliente. En un pago pendiente depende de lo que el talón ofrece en ese momento. */
  protected readonly ayuda = computed(() => {
    if (this.vista() !== 'procesando') {
      return this.presentacion().ayuda ?? null;
    }
    if (!this.agotado()) {
      return null;
    }
    if (this.urlPaginaDePago() !== null) {
      return AYUDA_PAGINA_ABIERTA;
    }
    return this.razon() === null ? AYUDA_SIN_RESPUESTA : null;
  });

  /** Ruta del crédito al que pertenece el intento. */
  protected readonly rutaCredito = computed(() => ['/creditos', this.pago()?.creditoId ?? '']);
}
