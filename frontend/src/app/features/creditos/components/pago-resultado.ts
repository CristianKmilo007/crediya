import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { esUrlHttps } from '@/core/navegador';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardCardImports } from '@/shared/components/card';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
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

/**
 * Resultado de un pago con Openpay (presentacional): dibuja la vista que le indica el contenedor y emite
 * `verificar` cuando el cliente pide consultar de nuevo. No llama a la API ni conoce los temporizadores.
 *
 * La vista `procesando` distingue dos casos por `pago.urlPago`: con URL, la página de pago de Openpay sigue abierta
 * ("Su pago todavía no se completó", con el último error de Openpay en `motivo` si lo hay y el enlace "Volver a la
 * página de pago"); sin URL, hay un pago en curso (por ejemplo, efectivo en una tienda): se muestra el `motivo` y no
 * se ofrece volver, porque un segundo pago no está permitido. Las consultas automáticas no cambian.
 *
 * La vista `rechazado` habla solo de este intento y no afirma que la cuota siga pendiente: pudo pagarse después con
 * otro. Es lo normal cuando el cliente dejó abierta la página de Openpay y pagó con una tarjeta guardada.
 *
 * Accesibilidad: el resultado vive en una región `aria-live="polite"` que se marca ocupada (`aria-busy`) mientras
 * se consulta, así un lector de pantalla anuncia el cambio de "confirmando" al resultado; cada vista tiene su
 * propio `h2` bajo el `h1` de la página.
 */
@Component({
  selector: 'app-pago-resultado',
  imports: [
    RouterLink,
    DineroPipe,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardSkeletonComponent,
    ...ZardCardImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <z-card>
      <z-card-content>
        <div
          class="flex flex-col gap-4 py-2"
          aria-live="polite"
          aria-atomic="true"
          [attr.aria-busy]="vista() === 'confirmando' || consultando()"
          data-testid="resultado-pago"
        >
          @switch (vista()) {
            @case ('confirmando') {
              <h2 class="text-xl font-semibold">Estamos confirmando su pago con Openpay…</h2>
              <z-skeleton class="h-6 w-2/3" />
            }
            @case ('aprobado') {
              <h2 class="text-xl font-semibold">Su pago fue aprobado</h2>
              <p>
                La cuota {{ pago()?.numeroCuota }} por
                <strong class="cifras">{{ pago()?.valor | dinero }}</strong>
                quedó pagada.
              </p>
              @if (pago()?.motivo; as aviso) {
                <z-alert zTitle="Tenga en cuenta" [zDescription]="aviso" />
              }
              <div>
                <a z-button class="h-10" [routerLink]="rutaCredito()">Ver el crédito</a>
              </div>
            }
            @case ('procesando') {
              @if (pago()?.urlPago) {
                <h2 class="text-xl font-semibold">Su pago todavía no se completó</h2>
                @if (pago()?.motivo; as motivo) {
                  <p data-testid="motivo-pago">{{ motivo }}</p>
                }
                <p class="text-muted-foreground">
                  La página de pago sigue abierta: puede volver a ella para completar el pago.
                </p>
              } @else {
                <h2 class="text-xl font-semibold">Su pago está en curso</h2>
                @if (pago()?.motivo; as motivo) {
                  <p data-testid="motivo-pago">{{ motivo }}</p>
                }
              }
              @if (agotado()) {
                <p>Aún no tenemos una respuesta definitiva. Puede verificar de nuevo en unos segundos.</p>
                <div class="flex flex-wrap gap-2">
                  <button
                    type="button"
                    z-button
                    class="h-10"
                    [disabled]="consultando()"
                    (click)="verificar.emit()"
                  >
                    Verificar de nuevo
                  </button>
                  @if (urlPaginaDePago(); as url) {
                    <a z-button zType="outline" class="h-10" [href]="url">
                      Volver a la página de pago
                    </a>
                  }
                </div>
              } @else {
                <p>Volveremos a consultar automáticamente. No cierre esta página.</p>
              }
            }
            @case ('rechazado') {
              <h2 class="text-xl font-semibold">El pago no fue aprobado.</h2>
              @if (pago()?.motivo; as motivo) {
                <p>{{ motivo }}</p>
              }
              <p class="text-muted-foreground">
                Si la cuota sigue pendiente, puede intentar el pago de nuevo desde el crédito.
              </p>
              <div>
                <a z-button class="h-10" [routerLink]="rutaCredito()">Volver al crédito</a>
              </div>
            }
            @case ('fallido') {
              <h2 class="text-xl font-semibold">No se pudo completar el pago.</h2>
              @if (pago()?.motivo; as motivo) {
                <p>{{ motivo }}</p>
              }
              <div>
                <a z-button class="h-10" [routerLink]="rutaCredito()">Volver al crédito</a>
              </div>
            }
            @case ('no-encontrado') {
              <h2 class="text-xl font-semibold">No encontramos ese intento de pago.</h2>
              <p class="text-muted-foreground">
                Puede que el enlace sea incorrecto o que el pago no sea suyo.
              </p>
              <div>
                <a z-button class="h-10" routerLink="/creditos">Ir a Mis créditos</a>
              </div>
            }
            @case ('sin-pasarela') {
              <h2 class="text-xl font-semibold">
                No pudimos comunicarnos con Openpay en este momento.
              </h2>
              <p class="text-muted-foreground">
                Su pago no se perdió: puede verificar de nuevo en unos segundos.
              </p>
              <div>
                <button
                  type="button"
                  z-button
                  class="h-10"
                  [disabled]="consultando()"
                  (click)="verificar.emit()"
                >
                  Verificar de nuevo
                </button>
              </div>
            }
            @case ('sin-conexion') {
              <h2 class="text-xl font-semibold">
                No pudimos comunicarnos con el servidor. Intente verificar de nuevo en unos minutos.
              </h2>
              <p class="text-muted-foreground">Su pago no se perdió.</p>
              <div>
                <button
                  type="button"
                  z-button
                  class="h-10"
                  [disabled]="consultando()"
                  (click)="verificar.emit()"
                >
                  Verificar de nuevo
                </button>
              </div>
            }
            @case ('deshabilitado') {
              <h2 class="text-xl font-semibold">El pago en línea no está disponible</h2>
              <p>{{ mensaje() }}</p>
              <div>
                <a z-button class="h-10" routerLink="/creditos">Ir a Mis créditos</a>
              </div>
            }
            @default {
              <h2 class="text-xl font-semibold">No pudimos confirmar su pago</h2>
              <p>{{ mensaje() }}</p>
              <div>
                <button
                  type="button"
                  z-button
                  class="h-10"
                  [disabled]="consultando()"
                  (click)="verificar.emit()"
                >
                  Verificar de nuevo
                </button>
              </div>
            }
          }
        </div>
      </z-card-content>
    </z-card>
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

  /** Ruta del crédito al que pertenece el intento. */
  protected rutaCredito(): string[] {
    return ['/creditos', this.pago()?.creditoId ?? ''];
  }

  /** La página de pago de Openpay, solo si es una dirección `https:` (nunca se enlaza otra cosa). */
  protected urlPaginaDePago(): string | null {
    const url = this.pago()?.urlPago;
    return esUrlHttps(url) ? url : null;
  }
}
