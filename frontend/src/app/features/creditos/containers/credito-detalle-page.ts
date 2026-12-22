import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { catchError, tap, throwError } from 'rxjs';

import { NAVEGADOR, esUrlHttps } from '@/core/navegador';
import { RELOJ } from '@/core/reloj';
import { crearUuid } from '@/core/uuid';
import { esApiError, esErrorDeConexion, MENSAJE_ERROR_INESPERADO } from '@/core/http/api-error';
import { crearCargaRemota } from '@/core/http/carga-remota';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { ZardSonnerService } from '@/shared/components/sonner';
import { ZardTabsImports } from '@/shared/components/tabs';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';
import { hoyEnBogota } from '@/shared/ui/fecha';

import { OpenpayService } from '@/features/tarjetas/data-access/openpay.service';
import { TarjetasApi } from '@/features/tarjetas/data-access/tarjetas.api';
import { CODIGO_TARJETA_NO_ENCONTRADA, Tarjeta } from '@/features/tarjetas/models/tarjeta.model';

import { CreditoResumenComponent } from '../components/credito-resumen';
import { MovimientosListaComponent } from '../components/movimientos-lista';
import { PagoDialogoComponent } from '../components/pago-dialogo';
import {
  CargaTarjetasPago,
  EstadoPagoTarjeta,
  ID_FORMULARIO_PAGO_TARJETA,
  LectorPago,
  MENSAJE_LECTOR_NO_CARGO,
} from '../components/pago-tarjetas';
import { TalonarioComponent } from '../components/talonario';
import { CreditosApi } from '../data-access/creditos.api';
import {
  CODIGO_CREDITO_NO_ENCONTRADO,
  CODIGO_CUOTA_YA_PAGADA,
  CODIGO_PAGO_DUPLICADO,
  ConfigTarjetas,
  Cuota,
  ESTADO_CREDITO,
  ESTADO_PAGO_EN_LINEA,
  Movimiento,
  PagoEnLinea,
  Pasarela,
  PASARELA,
} from '../models/credito.model';

/** Posición de la pestaña "Movimientos" dentro del grupo de pestañas (la otra, "Cuotas", es la 0). */
const PESTANA_MOVIMIENTOS = 1;

/** Avisos al cliente; son constantes para que las pruebas y la pantalla digan lo mismo. */
export const MENSAJE_PAGO_DUPLICADO = 'Este pago ya estaba registrado.';
export const MENSAJE_CUOTA_YA_PAGADA = 'Esta cuota ya estaba pagada.';
export const mensajePagoRegistrado = (numero: number) =>
  `Pago registrado: la cuota ${numero} quedó pagada.`;
/** Aviso cuando, al iniciar un pago con Openpay, la cuota resulta ya pagada (un intento anterior sí se aprobó). */
export const MENSAJE_CUOTA_YA_QUEDO_PAGADA = 'La cuota ya quedó pagada.';
/** Error cuando Openpay no entrega una dirección `https:` válida para la página de pago. */
export const MENSAJE_URL_PAGO_INVALIDA =
  'No recibimos una dirección segura para continuar con Openpay. Intente de nuevo en unos minutos.';
/** Éxito de un pago con una tarjeta guardada. */
export const mensajePagoConTarjetaAprobado = (numero: number) =>
  `Pago aprobado. La cuota ${numero} quedó pagada.`;
/** Rechazo de un pago con tarjeta guardada cuando el servidor no da un motivo. */
export const MENSAJE_PAGO_CON_TARJETA_RECHAZADO =
  'El pago no fue aprobado. Pruebe con otra tarjeta o pague en la página de Openpay.';
/** Error cuando el intento de pago no quedó pendiente ni aprobado y el servidor no dio un motivo. */
export const MENSAJE_PAGO_NO_INICIADO = 'No fue posible iniciar el pago con Openpay. Intente de nuevo.';

/**
 * Página "Detalle del crédito" (`/creditos/:id`, rol CLIENTE) — contenedor. Es la pantalla con más estado de
 * la aplicación, así que conviene leerla por partes:
 *
 *  1. **Carga del crédito** (`GET /api/creditos/{id}`) con `crearCargaRemota`. El `id` llega de la ruta por
 *     `input()` y, si cambia, todo se reinicia. Un 404 `CREDITO_NO_ENCONTRADO` (no existe o es de otro
 *     cliente: cartera no distingue) muestra una pantalla de "no encontrado".
 *  2. **Talonario** (pestaña "Cuotas"): lo dibuja `app-talonario` con "hoy" tomado del reloj inyectable.
 *  3. **Movimientos** (pestaña "Movimientos"): se piden la primera vez que se abre la pestaña. Como
 *     `crearCargaRemota` reemplaza sus datos en cada carga, este contenedor acumula las páginas en su propia
 *     señal; "Cargar más" envía `siguienteCursor` como `antesDe`, y si falla se conservan los movimientos ya
 *     cargados. En cambio, si falla la PRIMERA página (la carga inicial o la recarga tras un pago) se descartan
 *     la lista y el cursor: así "Cargar más" nunca agrega páginas a una lista vencida y solo queda "Reintentar".
 *  4. **Pago**: un diálogo de confirmación y una petición con `Idempotency-Key`.
 *     - Cada intento (cada diálogo confirmado) crea su propia llave con `crearUuid()`.
 *     - La llave se conserva únicamente para reintentar el MISMO intento tras un error de conexión: si la
 *       primera petición sí llegó al servidor, el reintento recibe 409 `PAGO_DUPLICADO` en vez de cobrar dos
 *       veces (el mismo patrón de Stripe). Sobrevive también a cerrar y reabrir el diálogo, siempre que sea la
 *       misma cuota.
 *     - Con éxito o con un error de negocio la llave se descarta: el siguiente intento es otro pago.
 *  5. **Pago con Openpay**: la pasarela activa se pregunta una vez (`GET .../pasarela`, la API la guarda para toda
 *     la sesión) al abrir la página, solo para que la pista bajo "Pagar cuota" sea la correcta (si falla, no hay
 *     pista), y otra vez, con la misma consulta guardada, al pulsar "Pagar cuota". Con `simulada` todo ocurre como en el punto 4. Con `openpay` el diálogo
 *     muestra el valor que se cobrará y, sin tarjetas guardadas, solo la página de pago de Openpay (tarjeta, PSE o
 *     efectivo en tienda): su botón "Continuar a Openpay" INICIA el pago (`POST .../pago-en-linea`, sin llave de idempotencia:
 *     repetirlo es seguro porque cartera reutiliza el intento pendiente):
 *     - intento PENDIENTE con `urlPago` `https:` → se envía al navegador completo a la página de pago de Openpay, a
 *       través del token `NAVEGADOR` (las pruebas lo reemplazan); una dirección que no sea `https:` es un error;
 *     - intento PENDIENTE sin `urlPago` y con `motivo` → ya hay un pago en curso (por ejemplo, una referencia de
 *       efectivo): el `motivo` se muestra como aviso informativo dentro del diálogo, sin navegar ni ofrecer reintentar;
 *     - intento APROBADO → la cuota ya estaba pagada: se avisa, se cierra el diálogo y se recarga el crédito;
 *     - cualquier error (409 `PAGO_EN_CURSO`, 503 `PASARELA_NO_DISPONIBLE`...) → su mensaje dentro del diálogo,
 *       con el botón activo otra vez para reintentar.
 * 6. **Pago con tarjeta guardada** (solo con `openpay` y `tarjetas` no nulo en la respuesta de la pasarela): al abrir el
 *     diálogo se carga la lista de tarjetas (`GET /api/creditos/tarjetas`) y se prepara Openpay.js; nunca se carga
 *     en modo simulado ni sin `tarjetas`. El diálogo las ofrece como opciones (la primera viene elegida) junto a
 *     "Otro medio de pago" (la página de Openpay), con un único botón principal: "Pagar $X" o "Continuar a Openpay".
 *     Al pagar con una tarjeta se pide el identificador del dispositivo al formulario del
 *     diálogo y se envía `POST .../pago-con-tarjeta` con `{ tarjetaId, deviceSessionId }`:
 *     - APROBADO → aviso, cierra el diálogo y recarga el crédito, igual que el pago simulado;
 *     - PENDIENTE con `urlPago` `https:` → 3D Secure: se envía el navegador (token `NAVEGADOR`), con la misma
 *       comprobación de dirección segura; una dirección insegura se rechaza con un mensaje;
 *     - PENDIENTE sin `urlPago` → Openpay aún confirma: se navega a `/creditos/pagos/{intentoId}`;
 *     - RECHAZADO (u otro estado) → su `motivo` dentro del diálogo, con el diálogo abierto;
 *     - error → su mensaje dentro del diálogo; un 404 `TARJETA_NO_ENCONTRADA` recarga además la lista. La opción
 *       "Otro medio de pago" sigue disponible en todos los casos.
 *     Si no se puede saber la pasarela (error 5xx, de red o una cartera sin el endpoint), el diálogo se abre en modo
 *     `simulada`, el predeterminado: así el pago simulado sigue disponible. Si Openpay estaba activo, cartera
 *     responde 409 `PAGO_SIMULADO_DESHABILITADO` y se muestra su mensaje. El error de la consulta no se guarda.
 *
 * Equivalente en React: un componente de página con `useQuery` para el crédito, `useInfiniteQuery` para los
 * movimientos y `useMutation` para el pago, con la llave guardada en un `useRef`.
 */
@Component({
  selector: 'app-credito-detalle-page',
  imports: [
    RouterLink,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    ...ZardTabsImports,
    EncabezadoPaginaComponent,
    CreditoResumenComponent,
    MovimientosListaComponent,
    PagoDialogoComponent,
    TalonarioComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Detalle del crédito"
      descripcion="Revise su saldo, sus cuotas y sus movimientos."
    >
      <a z-button zType="outline" class="h-10" routerLink="/creditos">Volver a Mis créditos</a>
    </app-encabezado-pagina>

    @if (noEncontrado()) {
      <z-empty
        zTitle="No encontramos este crédito"
        zDescription="Puede que el enlace sea incorrecto o que el crédito no esté entre los suyos."
      >
        <a z-button class="h-10" routerLink="/creditos">Volver a Mis créditos</a>
      </z-empty>
    } @else {
      @if (error(); as fallo) {
        <z-alert
          class="mb-3"
          zType="destructive"
          zRole="alert"
          zTitle="No fue posible cargar el crédito"
          [zDescription]="fallo.mensaje"
        />
        <button z-button zType="outline" class="mb-4 h-10" type="button" (click)="cargar()">
          Reintentar
        </button>
      }

      @if (credito(); as c) {
        <app-credito-resumen [credito]="c" />

        @if (pagado()) {
          <z-alert
            class="mt-4"
            zRole="status"
            zTitle="Crédito pagado"
            zDescription="Pagó todas las cuotas de este crédito. No tiene pagos pendientes."
          />
        }

        @if (alertaPago(); as mensaje) {
          <z-alert
            class="mt-4"
            zType="destructive"
            zRole="alert"
            zTitle="No se pudo registrar el pago"
            [zDescription]="mensaje"
          />
        }

        <z-tab-group class="mt-6" (zTabChange)="alCambiarPestana($event.index)">
          <z-tab label="Cuotas">
            <div class="pt-4">
              <app-talonario
                [cuotas]="c.cuotas"
                [hoy]="hoy()"
                [puedePagar]="!pagado()"
                [pagoEnCurso]="pagando() || consultandoPasarela()"
                [recienPagada]="recienPagada()"
                [pasarela]="pasarelaConocida()"
                (pagar)="solicitarPago($event)"
              />
            </div>
          </z-tab>
          <z-tab label="Movimientos">
            <div class="pt-4">
              <app-movimientos-lista
                [movimientos]="movimientos()"
                [cargando]="cargandoMovimientos()"
                [error]="errorMovimientos()"
                [hayMas]="hayMas()"
                (cargarMas)="cargarMasMovimientos()"
                (reintentar)="reintentarMovimientos()"
              />
            </div>
          </z-tab>
        </z-tab-group>

        <app-pago-dialogo
          [abierto]="dialogoAbierto()"
          (abiertoChange)="alCambiarDialogo($event)"
          [numero]="numeroPorPagar()"
          [valor]="valorPorPagar()"
          [enviando]="pagando()"
          [pasarela]="pasarela()"
          [error]="errorDeConexion() ?? errorDeInicio()"
          [enCurso]="avisoEnCurso()"
          [tarjetas]="estadoTarjetas()"
          (confirmar)="confirmarPago()"
          (pagarConTarjeta)="pagarConTarjeta($event)"
        />
      } @else if (cargando()) {
        <div class="flex flex-col gap-4" role="status" aria-busy="true">
          <span class="sr-only">Cargando el crédito…</span>
          <z-skeleton class="h-32 w-full" />
          <z-skeleton class="h-72 w-full" />
        </div>
      }
    }
  `,
})
export class CreditoDetallePage {
  /** Identificador del crédito (parámetro `:id` de la ruta, entregado por `withComponentInputBinding`). */
  readonly id = input.required<string>();

  private readonly api = inject(CreditosApi);
  private readonly sonner = inject(ZardSonnerService);
  private readonly reloj = inject(RELOJ);
  private readonly destroyRef = inject(DestroyRef);
  private readonly navegador = inject(NAVEGADOR);
  private readonly router = inject(Router);
  private readonly tarjetasApi = inject(TarjetasApi);
  private readonly openpay = inject(OpenpayService);

  // --- el crédito ---------------------------------------------------------------------------------------

  /** El día de hoy en Bogotá; se refresca con cada carga para que una pantalla abierta toda la noche no quede vieja. */
  private readonly hoyActual = signal(hoyEnBogota(this.reloj()));
  protected readonly hoy = this.hoyActual.asReadonly();

  private readonly carga = crearCargaRemota(() =>
    this.api.obtener(this.id()).pipe(tap(() => this.hoyActual.set(hoyEnBogota(this.reloj())))),
  );

  /** El crédito cargado, solo si corresponde al `id` actual (evita mostrar el anterior al cambiar de ruta). */
  protected readonly credito = computed(() => {
    const datos = this.carga.datos();
    return datos !== null && datos.id === this.id() ? datos : null;
  });
  protected readonly cargando = this.carga.cargando;
  protected readonly error = computed(() => (this.noEncontrado() ? null : this.carga.error()));
  protected readonly noEncontrado = computed(
    () => this.carga.error()?.codigo === CODIGO_CREDITO_NO_ENCONTRADO,
  );
  protected readonly pagado = computed(() => this.credito()?.estado === ESTADO_CREDITO.PAGADO);

  // --- movimientos --------------------------------------------------------------------------------------

  /** Movimientos acumulados de todas las páginas cargadas; `null` hasta que llega la primera. */
  protected readonly movimientos = signal<readonly Movimiento[] | null>(null);
  private readonly cursor = signal<string | null>(null);
  protected readonly hayMas = computed(() => this.cursor() !== null);
  /** Cursor de la página que se está pidiendo; `null` es la primera. Se conserva para reintentar la misma. */
  private antesDe: string | null = null;
  private movimientosPedidos = false;

  private readonly cargaMovimientos = crearCargaRemota(() => {
    const id = this.id();
    const antesDe = this.antesDe;
    return this.api.movimientos(id, antesDe).pipe(
      tap((pagina) => {
        if (id !== this.id()) {
          return; // respuesta tardía de otro crédito
        }
        // La primera página reemplaza lo acumulado (también al recargar tras un pago); las demás se agregan.
        this.movimientos.update((actuales) =>
          antesDe === null ? pagina.items : [...(actuales ?? []), ...pagina.items],
        );
        this.cursor.set(pagina.siguienteCursor);
      }),
      catchError((fallo: unknown) => {
        // Si falla la PRIMERA página (la carga inicial o la recarga tras un pago) lo acumulado ya es viejo:
        // se descarta junto con el cursor, para que "Cargar más" jamás agregue páginas a una lista vencida.
        // Si falla una página siguiente se conserva lo cargado y "Reintentar" repite esa misma página.
        if (antesDe === null && id === this.id()) {
          this.movimientos.set(null);
          this.cursor.set(null);
        }
        return throwError(() => fallo);
      }),
    );
  });
  protected readonly cargandoMovimientos = this.cargaMovimientos.cargando;
  protected readonly errorMovimientos = this.cargaMovimientos.error;

  // --- pago ---------------------------------------------------------------------------------------------

  protected readonly dialogoAbierto = signal(false);
  protected readonly pagando = signal(false);
  /** Pasarela activa para el pago en curso; se fija antes de abrir el diálogo. */
  protected readonly pasarela = signal<Pasarela>(PASARELA.SIMULADA);
  /**
   * Pasarela activa tal como se conoce, o `null` mientras no se sabe (la consulta de la carga aún no responde o
   * falló). Solo alimenta la pista bajo "Pagar cuota"; el diálogo usa `pasarela`.
   */
  protected readonly pasarelaConocida = signal<Pasarela | null>(null);
  /** `true` mientras se consulta la pasarela tras pulsar "Pagar cuota" (el diálogo aún no se abre). */
  protected readonly consultandoPasarela = signal(false);
  /** Datos públicos de Openpay para las tarjetas guardadas; `null` si no hay (simulada o sin llave pública). */
  private readonly configTarjetas = signal<ConfigTarjetas | null>(null);
  protected readonly cargaTarjetas = signal<CargaTarjetasPago>('cargando');
  protected readonly lectorTarjetas = signal<LectorPago>('preparando');
  protected readonly tarjetasGuardadas = signal<readonly Tarjeta[]>([]);
  protected readonly pagandoConTarjeta = signal(false);
  protected readonly avisoTarjeta = signal<string | null>(null);
  /** Cuenta las cargas de la lista: una respuesta de una carga anterior (o de un diálogo cerrado) se descarta. */
  private cargasDeTarjetas = 0;
  /**
   * Estado del pago con tarjeta guardada del diálogo, o `null` (sin selector) si el diálogo no es de
   * Openpay o la respuesta de la pasarela no trajo `tarjetas`.
   */
  protected readonly estadoTarjetas = computed<EstadoPagoTarjeta | null>(() =>
    this.pasarela() === PASARELA.OPENPAY && this.configTarjetas() !== null
      ? {
          carga: this.cargaTarjetas(),
          lector: this.lectorTarjetas(),
          tarjetas: this.tarjetasGuardadas(),
          pagando: this.pagandoConTarjeta(),
          aviso: this.avisoTarjeta(),
        }
      : null,
  );
  /** Error del último intento de iniciar un pago con Openpay; se muestra dentro del diálogo. */
  protected readonly errorDeInicio = signal<string | null>(null);
  /** Aviso de un pago que ya está en curso para la cuota (sin URL de pago); se muestra dentro del diálogo. */
  protected readonly avisoEnCurso = signal<string | null>(null);
  /** Error de conexión del intento en curso: mantiene abierto el diálogo con "Reintentar pago". */
  protected readonly errorDeConexion = signal<string | null>(null);
  /** Error de negocio o inesperado del último intento, mostrado como alerta de la página. */
  protected readonly alertaPago = signal<string | null>(null);
  /**
   * Cuota que se pagó con éxito en esta sesión: su sello "Pagada" entra con animación. Se fija antes de
   * recargar, así que el cupón compacto de esa cuota nace ya sabiendo que es nuevo. Los demás sellos, y los
   * de un crédito que se abre ya pagado, aparecen quietos. Las pestañas no se destruyen al cambiar, así que
   * volver a "Cuotas" no repite la animación.
   */
  protected readonly recienPagada = signal<number | null>(null);
  private readonly cuotaPorPagar = signal<Cuota | null>(null);
  protected readonly numeroPorPagar = computed(() => this.cuotaPorPagar()?.numero ?? 0);
  protected readonly valorPorPagar = computed(() => this.cuotaPorPagar()?.valor ?? 0);
  /**
   * `Idempotency-Key` del intento actual; `null` cuando no hay un intento que reintentar. Solo sobrevive a un
   * error de conexión (con éxito o con un error de negocio se descarta), de modo que si no es `null` al abrir
   * el diálogo es porque el último intento terminó sin saberse si el pago llegó.
   */
  private llave: string | null = null;
  /** Número de la cuota a la que pertenece `llave`: la llave solo se reutiliza para esa misma cuota. */
  private llaveCuota: number | null = null;

  constructor() {
    // Se carga (y se reinicia todo) cada vez que cambia el `id`; los `input()` ya están asignados en un effect.
    effect(() => {
      this.id();
      untracked(() => {
        this.movimientos.set(null);
        this.cursor.set(null);
        this.antesDe = null;
        this.movimientosPedidos = false;
        this.alertaPago.set(null);
        this.recienPagada.set(null);
        // Otro crédito: una llave pendiente del anterior no vale.
        this.llave = null;
        this.llaveCuota = null;
        this.carga.cargar();
      });
    });
    this.consultarPasarelaAlCargar();
  }

  /**
   * Pregunta la pasarela activa al abrir la página, para que la pista bajo "Pagar cuota" sea la correcta desde el
   * principio. Usa la misma consulta guardada de la API: si el cliente pulsa "Pagar cuota" mientras viaja, ambos
   * comparten la respuesta. Si falla no se muestra nada: la pista queda oculta y el clic vuelve a preguntar.
   */
  private consultarPasarelaAlCargar(): void {
    this.api
      .pasarela()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ pasarela }) => this.pasarelaConocida.set(pasarela),
        error: () => undefined,
      });
  }

  protected cargar(): void {
    this.carga.cargar();
  }

  // --- pestañas y movimientos ---------------------------------------------------------------------------

  /** La primera vez que se abre "Movimientos" se pide su primera página. */
  protected alCambiarPestana(indice: number): void {
    if (indice === PESTANA_MOVIMIENTOS && !this.movimientosPedidos) {
      this.movimientosPedidos = true;
      this.cargarPrimeraPaginaDeMovimientos();
    }
  }

  protected cargarMasMovimientos(): void {
    this.antesDe = this.cursor();
    this.cargaMovimientos.cargar();
  }

  /** Repite la última página que falló (la misma `antesDe`). */
  protected reintentarMovimientos(): void {
    this.cargaMovimientos.cargar();
  }

  private cargarPrimeraPaginaDeMovimientos(): void {
    this.antesDe = null;
    this.cargaMovimientos.cargar();
  }

  // --- pago ---------------------------------------------------------------------------------------------

  /**
   * El cliente pulsó "Pagar cuota": averigua la pasarela activa y abre el diálogo. Si la pasarela no se puede
   * consultar se abre el diálogo en modo `simulada` (el predeterminado) con el flujo simulado de siempre; si en
   * realidad Openpay estaba activo, cartera rechaza ese pago con 409 `PAGO_SIMULADO_DESHABILITADO`.
   */
  protected solicitarPago(numero: number): void {
    const cuota = this.credito()?.cuotas.find((c) => c.numero === numero);
    if (!cuota || this.pagando() || this.consultandoPasarela()) {
      return;
    }
    this.consultandoPasarela.set(true);
    this.alertaPago.set(null);
    this.api
      .pasarela()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ pasarela, tarjetas }) => {
          this.consultandoPasarela.set(false);
          this.pasarela.set(pasarela);
          this.pasarelaConocida.set(pasarela);
          this.configTarjetas.set(pasarela === PASARELA.OPENPAY ? (tarjetas ?? null) : null);
          this.abrirDialogoDePago(cuota);
        },
        error: () => {
          // Sin respuesta de la consulta (5xx, red caída o una cartera anterior sin el endpoint) se abre el pago
          // simulado, que es el predeterminado. Es seguro: si Openpay sí estuviera activo, el endpoint simulado
          // responde 409 `PAGO_SIMULADO_DESHABILITADO` y su mensaje se muestra con el manejo de errores habitual.
          // El error no queda guardado en la API, así que el próximo clic vuelve a consultar.
          this.consultandoPasarela.set(false);
          this.pasarela.set(PASARELA.SIMULADA);
          this.configTarjetas.set(null);
          this.abrirDialogoDePago(cuota);
        },
      });
  }

  /**
   * Abre el diálogo. Normalmente empieza un intento nuevo (sin llave todavía), pero si el último intento de ESTA
   * misma cuota terminó con un error de conexión se conserva su llave: el cliente cerró el diálogo y lo reabre, y
   * si aquel pago sí había llegado el reintento recibe 409 `PAGO_DUPLICADO` en vez de cobrar dos veces.
   */
  private abrirDialogoDePago(cuota: Cuota): void {
    this.cuotaPorPagar.set(cuota);
    if (this.llave !== null && this.llaveCuota !== cuota.numero) {
      this.llave = null;
      this.llaveCuota = null;
    }
    this.errorDeConexion.set(null);
    this.errorDeInicio.set(null);
    this.avisoEnCurso.set(null);
    this.alertaPago.set(null);
    this.dialogoAbierto.set(true);
    this.prepararTarjetas();
  }

  /** El cliente confirmó (o reintentó) el pago. */
  protected confirmarPago(): void {
    const cuota = this.cuotaPorPagar();
    if (!cuota || this.pagando() || this.pagandoConTarjeta()) {
      return;
    }
    if (this.pasarela() === PASARELA.OPENPAY) {
      this.iniciarPagoEnLinea(cuota);
      return;
    }
    // Una llave por intento: se crea en la primera confirmación y solo sobrevive a un error de conexión.
    this.llave ??= crearUuid();
    this.llaveCuota = cuota.numero;
    this.pagando.set(true);
    this.errorDeConexion.set(null);

    this.api
      .pagar(this.id(), cuota.numero, this.llave)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.terminarIntento();
          this.sonner.success(mensajePagoRegistrado(cuota.numero));
          this.recienPagada.set(cuota.numero);
          this.recargar();
        },
        error: (fallo: unknown) => this.alFallarElPago(fallo),
      });
  }

  /** Inicia el pago con Openpay: no usa llave de idempotencia porque repetirlo reutiliza el intento pendiente. */
  private iniciarPagoEnLinea(cuota: Cuota): void {
    this.pagando.set(true);
    this.errorDeInicio.set(null);
    this.avisoEnCurso.set(null);
    // El diálogo tiene un solo botón para los dos caminos: el rechazo de una tarjeta ya no aplica a este intento.
    this.avisoTarjeta.set(null);
    this.api
      .iniciarPagoEnLinea(this.id(), cuota.numero)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pago) => this.alIniciarseElPagoEnLinea(pago, cuota),
        error: (fallo: unknown) => {
          // Cualquier error deja el diálogo abierto con su mensaje y el botón activo para reintentar.
          this.pagando.set(false);
          this.errorDeInicio.set(esApiError(fallo) ? fallo.mensaje : MENSAJE_ERROR_INESPERADO);
        },
      });
  }

  /** Decide qué hacer con el intento que devolvió cartera al iniciar un pago con Openpay. */
  private alIniciarseElPagoEnLinea(pago: PagoEnLinea, cuota: Cuota): void {
    if (pago.estado === ESTADO_PAGO_EN_LINEA.APROBADO) {
      // Un intento anterior sí se aprobó: no hay nada que pagar. `motivo` puede traer un aviso (p. ej. reembolso).
      this.terminarIntento();
      if (pago.motivo) {
        this.sonner.success(MENSAJE_CUOTA_YA_QUEDO_PAGADA, { description: pago.motivo });
      } else {
        this.sonner.success(MENSAJE_CUOTA_YA_QUEDO_PAGADA);
      }
      this.recienPagada.set(cuota.numero);
      this.recargar();
      return;
    }
    if (pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE && esUrlHttps(pago.urlPago)) {
      this.navegador.irA(pago.urlPago);
      // Si el navegador vuelve a esta página (botón "atrás"), el botón debe estar activo, no ocupado para siempre.
      this.pagando.set(false);
      return;
    }
    this.pagando.set(false);
    if (pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE && !pago.urlPago && pago.motivo) {
      // Ya hay un pago en curso (p. ej. una referencia de efectivo): no es un error ni se puede reintentar.
      this.avisoEnCurso.set(pago.motivo);
      return;
    }
    this.errorDeInicio.set(
      pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE
        ? MENSAJE_URL_PAGO_INVALIDA
        : (pago.motivo ?? MENSAJE_PAGO_NO_INICIADO),
    );
  }

  /**
   * - Error de conexión (estado 0 o `SIN_CONEXION`): no se sabe si el pago llegó. Se conserva la llave y el
   *   diálogo sigue abierto para reintentar el mismo intento.
   * - 409 `PAGO_DUPLICADO`: ese intento ya estaba aplicado; se avisa y se recarga para ver el resultado.
   * - 409 `CUOTA_YA_PAGADA`: la cuota ya estaba pagada (otra pestaña, otro intento); se trata igual: aviso
   *   informativo y recarga.
   * - Cualquier otro error (422 `CUOTA_FUERA_DE_ORDEN`, 409 `ESTADO_INVALIDO` —el crédito ya estaba pagado—,
   *   409 `CONFLICTO_CONCURRENCIA`, 404 `CREDITO_NO_ENCONTRADO` o `CUOTA_NO_ENCONTRADA`, 500...): se muestra el
   *   mensaje del backend y se recarga, porque el calendario que ve el cliente pudo quedar viejo.
   */
  private alFallarElPago(fallo: unknown): void {
    this.pagando.set(false);
    if (esApiError(fallo) && esErrorDeConexion(fallo)) {
      this.errorDeConexion.set(fallo.mensaje);
      return;
    }
    this.terminarIntento();
    if (esApiError(fallo) && fallo.codigo === CODIGO_PAGO_DUPLICADO) {
      this.sonner.info(MENSAJE_PAGO_DUPLICADO);
    } else if (esApiError(fallo) && fallo.codigo === CODIGO_CUOTA_YA_PAGADA) {
      this.sonner.info(MENSAJE_CUOTA_YA_PAGADA);
    } else {
      this.alertaPago.set(esApiError(fallo) ? fallo.mensaje : MENSAJE_ERROR_INESPERADO);
    }
    this.recargar();
  }

  /** Cierra el intento: descarta la llave y el diálogo. */
  private terminarIntento(): void {
    this.llave = null;
    this.llaveCuota = null;
    this.pagando.set(false);
    this.errorDeConexion.set(null);
    this.errorDeInicio.set(null);
    this.avisoEnCurso.set(null);
    this.dialogoAbierto.set(false);
    this.pagandoConTarjeta.set(false);
    this.avisoTarjeta.set(null);
  }

  // --- pago con una tarjeta guardada --------------------------------------------------------------------

  /** Al abrir el diálogo de Openpay con tarjetas disponibles: carga la lista y prepara Openpay.js. */
  private prepararTarjetas(): void {
    this.avisoTarjeta.set(null);
    this.pagandoConTarjeta.set(false);
    const config = this.configTarjetas();
    if (this.pasarela() !== PASARELA.OPENPAY || config === null) {
      return;
    }
    this.cargarTarjetas();
    void this.prepararLector(config);
  }

  /** Pide la lista de tarjetas; si falla, el diálogo lo dice y la página de Openpay sigue disponible. */
  private cargarTarjetas(): void {
    const carga = ++this.cargasDeTarjetas;
    this.cargaTarjetas.set('cargando');
    this.tarjetasApi
      .listar()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (tarjetas) => {
          if (carga === this.cargasDeTarjetas) {
            this.tarjetasGuardadas.set(tarjetas);
            this.cargaTarjetas.set('lista');
          }
        },
        error: () => {
          if (carga === this.cargasDeTarjetas) {
            this.tarjetasGuardadas.set([]);
            this.cargaTarjetas.set('error');
          }
        },
      });
  }

  /** Carga Openpay.js (una sola vez por sesión); el botón de pago espera a que esté listo. */
  private async prepararLector(config: ConfigTarjetas): Promise<void> {
    this.lectorTarjetas.set('preparando');
    try {
      await this.openpay.preparar(config);
      this.lectorTarjetas.set('listo');
    } catch {
      this.lectorTarjetas.set('error');
    }
  }

  /** El cliente eligió pagar con una tarjeta guardada. */
  protected pagarConTarjeta(tarjetaId: string): void {
    const cuota = this.cuotaPorPagar();
    if (!cuota || this.pagando() || this.pagandoConTarjeta() || this.lectorTarjetas() !== 'listo') {
      return;
    }
    let deviceSessionId: string;
    try {
      // El formulario del selector ya está en el diálogo: Openpay.js le agrega el campo oculto del dispositivo.
      deviceSessionId = this.openpay.sesionDispositivo(ID_FORMULARIO_PAGO_TARJETA);
    } catch {
      this.avisoTarjeta.set(MENSAJE_LECTOR_NO_CARGO);
      return;
    }
    this.pagandoConTarjeta.set(true);
    this.avisoTarjeta.set(null);
    // Igual con un error al iniciar el pago en la página de Openpay: no aplica al cobro con tarjeta.
    this.errorDeInicio.set(null);
    this.api
      .pagarConTarjeta(this.id(), cuota.numero, { tarjetaId, deviceSessionId })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pago) => this.alPagarConTarjeta(pago, cuota),
        error: (fallo: unknown) => {
          this.pagandoConTarjeta.set(false);
          this.avisoTarjeta.set(esApiError(fallo) ? fallo.mensaje : MENSAJE_ERROR_INESPERADO);
          if (esApiError(fallo) && fallo.codigo === CODIGO_TARJETA_NO_ENCONTRADA) {
            // La tarjeta ya no existe (por ejemplo, se borró en otra pestaña): se actualiza la lista.
            this.cargarTarjetas();
          }
        },
      });
  }

  /** Decide qué hacer con el intento que devolvió cartera al cobrar con una tarjeta guardada. */
  private alPagarConTarjeta(pago: PagoEnLinea, cuota: Cuota): void {
    if (pago.estado === ESTADO_PAGO_EN_LINEA.APROBADO) {
      this.terminarIntento();
      this.sonner.success(mensajePagoConTarjetaAprobado(cuota.numero));
      this.recienPagada.set(cuota.numero);
      this.recargar();
      return;
    }
    if (pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE && pago.urlPago) {
      // El banco pide 3D Secure: solo se envía el navegador a una dirección `https:` sin credenciales.
      if (esUrlHttps(pago.urlPago)) {
        this.navegador.irA(pago.urlPago);
      } else {
        this.avisoTarjeta.set(MENSAJE_URL_PAGO_INVALIDA);
      }
      // Si el navegador vuelve a esta página (botón "atrás"), el botón debe estar activo, no ocupado para siempre.
      this.pagandoConTarjeta.set(false);
      return;
    }
    if (pago.estado === ESTADO_PAGO_EN_LINEA.PENDIENTE) {
      // Openpay aún confirma: la página de retorno confirma el intento y muestra su estado. El botón sigue
      // ocupado hasta que la navegación termine, para que no se pague dos veces.
      void this.router
        .navigate(['/creditos', 'pagos', pago.intentoId])
        .finally(() => this.pagandoConTarjeta.set(false));
      return;
    }
    this.pagandoConTarjeta.set(false);
    this.avisoTarjeta.set(pago.motivo ?? MENSAJE_PAGO_CON_TARJETA_RECHAZADO);
  }

  /**
   * El diálogo cambió de estado por una acción del cliente (Cancelar o Escape; nunca mientras viaja el pago).
   * Si se cierra tras un error de conexión no se sabe si el pago llegó: se recarga el crédito y los
   * movimientos ya cargados, así que un pago que sí se registró aparece. La llave se conserva: si el cliente
   * vuelve a pagar esa misma cuota (porque no llegó), reutiliza la llave y no se cobra dos veces.
   */
  protected alCambiarDialogo(abierto: boolean): void {
    this.dialogoAbierto.set(abierto);
    if (!abierto) {
      this.errorDeInicio.set(null);
      this.avisoEnCurso.set(null);
      this.avisoTarjeta.set(null);
      // Una respuesta de la lista que llegue con el diálogo cerrado se descarta.
      this.cargasDeTarjetas++;
    }
    if (!abierto && this.errorDeConexion() !== null) {
      this.errorDeConexion.set(null);
      this.recargar();
    }
  }

  /** Vuelve a pedir el crédito y, si ya se habían pedido, los movimientos (empezando por la primera página). */
  private recargar(): void {
    this.carga.cargar();
    // `movimientosPedidos` y no `movimientos() !== null`: tras un fallo de la primera página la lista quedó
    // vacía, pero la pestaña sigue en uso y debe reintentarse.
    if (this.movimientosPedidos) {
      this.cargarPrimeraPaginaDeMovimientos();
    }
  }
}
