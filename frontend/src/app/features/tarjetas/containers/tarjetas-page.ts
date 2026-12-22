import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom, map, of, switchMap, tap } from 'rxjs';

import { esApiError, MENSAJE_ERROR_INESPERADO } from '@/core/http/api-error';
import { crearCargaRemota } from '@/core/http/carga-remota';
import { ConfigTarjetas } from '@/features/creditos/models/credito.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { TarjetaBorrarDialogoComponent } from '../components/tarjeta-borrar-dialogo';
import {
  ID_FORMULARIO_TARJETA,
  TarjetaFormularioComponent,
} from '../components/tarjeta-formulario';
import { TarjetasListaComponent } from '../components/tarjetas-lista';
import { TarjetasApi } from '../data-access/tarjetas.api';
import {
  ErrorCargaOpenpay,
  ErrorTarjetaOpenpay,
  MENSAJE_OPENPAY_NO_CARGO,
  OpenpayService,
} from '../data-access/openpay.service';
import { LIMITE_TARJETAS, MENSAJE_LIMITE_TARJETAS, Tarjeta } from '../models/tarjeta.model';

/** Textos de la pantalla; son constantes para que las pruebas y la pantalla digan lo mismo. */
export const MENSAJE_TARJETAS_NO_DISPONIBLES =
  'Guardar tarjetas no está disponible en este ambiente.';
export const MENSAJE_SIN_TARJETAS = 'Todavía no tiene tarjetas guardadas.';
export const MENSAJE_TARJETA_GUARDADA = 'Tarjeta guardada.';
export const MENSAJE_TARJETA_BORRADA = 'Tarjeta borrada.';
export const MENSAJE_PRIVACIDAD =
  'Los datos de la tarjeta van directo a Openpay. CrediYa solo guarda una referencia para cobrarle.';
export const MENSAJE_MODO_PRUEBA = 'Modo de prueba: use una tarjeta de prueba de Openpay.';
/** Página de Openpay con las tarjetas de prueba. */
export const URL_TARJETAS_DE_PRUEBA = 'https://documents.openpay.co/pruebas';

/** Lo que carga la pantalla: los datos de Openpay (`null` si no hay tarjetas) y las tarjetas guardadas. */
interface TarjetasCargadas {
  config: ConfigTarjetas | null;
  tarjetas: Tarjeta[];
}

/** Mensaje de resultado que se anuncia en la región `aria-live`. */
interface Aviso {
  tipo: 'exito' | 'error';
  titulo: string;
  mensaje: string;
}

/** Estado de Openpay.js: cargando sus scripts, listo para leer tarjetas o con la carga fallida. */
type EstadoLector = 'preparando' | 'listo' | 'error';

/**
 * Página "Mis tarjetas" (`/tarjetas`, rol CLIENTE) — contenedor.
 *
 *  1. **Carga.** Pide los datos de Openpay (reutiliza la respuesta guardada de la pasarela) y, si guardar tarjetas
 *     está disponible, la lista. Si no lo está, dice por qué y no muestra el formulario ni carga Openpay.js.
 *  2. **Agregar.** El formulario lo lee Openpay.js directamente: aquí solo se pide el token y el identificador del
 *     dispositivo, se envían a cartera y se recarga la lista. Los datos de la tarjeta nunca pasan por este
 *     componente; el número y el CVV se borran tras cada intento, salga bien o mal.
 *  3. **Borrar.** Un diálogo confirma; después se borra y se recarga. Un 404 (ya no existía) también recarga y
 *     muestra el mensaje del servidor.
 *  4. **Límite.** Con 10 tarjetas se oculta el formulario y se pide borrar una.
 *
 * Los resultados se anuncian en una región `aria-live` para lectores de pantalla.
 *
 * Equivalente en React: una página con un `useQuery` para la lista y dos `useMutation` (guardar y borrar).
 */
@Component({
  selector: 'app-tarjetas-page',
  imports: [
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    EncabezadoPaginaComponent,
    TarjetaBorrarDialogoComponent,
    TarjetaFormularioComponent,
    TarjetasListaComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Mis tarjetas"
      descripcion="Guarde una tarjeta para pagar sus cuotas sin escribirla cada vez."
    />

    <!-- La región existe siempre: los lectores de pantalla solo anuncian cambios en una región ya presente. -->
    <div aria-live="polite" aria-atomic="true" class="mb-4 empty:hidden" data-testid="aviso">
      @if (aviso(); as a) {
        <z-alert
          [zType]="a.tipo === 'error' ? 'destructive' : 'default'"
          [zTitle]="a.titulo"
          [zDescription]="a.mensaje"
        />
      }
    </div>

    @if (error(); as fallo) {
      <z-alert
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar sus tarjetas"
        [zDescription]="fallo.mensaje"
      />
      <button z-button zType="outline" class="mt-3 h-10" type="button" (click)="cargar()">
        Reintentar
      </button>
    }

    @if (datos(); as d) {
      @if (d.config; as config) {
        <div class="grid gap-8 lg:grid-cols-2">
          <section aria-labelledby="titulo-guardadas">
            <h2 id="titulo-guardadas" class="mb-3 text-lg font-semibold">Tarjetas guardadas</h2>
            @if (d.tarjetas.length === 0) {
              <z-empty [zTitle]="mensajeSinTarjetas" />
            } @else {
              <app-tarjetas-lista [tarjetas]="d.tarjetas" (borrar)="pedirBorrar($event)" />
            }
          </section>

          <section aria-labelledby="titulo-agregar">
            <h2 id="titulo-agregar" class="mb-3 text-lg font-semibold">Agregar una tarjeta</h2>
            @if (d.tarjetas.length >= limite) {
              <p data-testid="limite">{{ mensajeLimite }}</p>
            } @else {
              <p class="mb-3 text-sm text-muted-foreground" data-testid="privacidad">
                {{ mensajePrivacidad }}
              </p>
              @if (config.sandbox) {
                <p class="mb-3 text-sm" data-testid="modo-prueba">
                  {{ mensajeModoPrueba }}
                  <a
                    class="underline underline-offset-2"
                    [href]="urlTarjetasDePrueba"
                    target="_blank"
                    rel="noopener noreferrer"
                    >Ver tarjetas de prueba</a
                  >
                </p>
              }
              <app-tarjeta-formulario
                [guardando]="guardando()"
                [deshabilitado]="lector() === 'preparando'"
                (guardar)="guardar(config)"
              />
            }
          </section>
        </div>
      } @else {
        <z-empty zTitle="Tarjetas no disponibles" [zDescription]="mensajeNoDisponible" />
      }
    } @else if (cargando()) {
      <div class="flex flex-col gap-3" role="status" aria-busy="true">
        <span class="sr-only">Cargando sus tarjetas…</span>
        @for (fila of esqueletos; track fila) {
          <z-skeleton class="h-20 w-full" />
        }
      </div>
    }

    <app-tarjeta-borrar-dialogo
      [abierto]="dialogoAbierto()"
      (abiertoChange)="alCambiarDialogo($event)"
      [tarjeta]="objetivo()"
      [borrando]="borrando()"
      (confirmar)="confirmarBorrado()"
    />
  `,
})
export class TarjetasPage {
  private readonly api = inject(TarjetasApi);
  private readonly openpay = inject(OpenpayService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly mensajeNoDisponible = MENSAJE_TARJETAS_NO_DISPONIBLES;
  protected readonly mensajeSinTarjetas = MENSAJE_SIN_TARJETAS;
  protected readonly mensajeLimite = MENSAJE_LIMITE_TARJETAS;
  protected readonly mensajePrivacidad = MENSAJE_PRIVACIDAD;
  protected readonly mensajeModoPrueba = MENSAJE_MODO_PRUEBA;
  protected readonly urlTarjetasDePrueba = URL_TARJETAS_DE_PRUEBA;
  protected readonly limite = LIMITE_TARJETAS;
  protected readonly esqueletos = [1, 2, 3];

  private readonly formulario = viewChild(TarjetaFormularioComponent);

  // --- carga --------------------------------------------------------------------------------------------

  /**
   * Datos de Openpay y lista, en una sola carga: sin tarjetas disponibles no se pide la lista (el servidor
   * respondería 409). Al llegar los datos de Openpay se empieza a cargar Openpay.js, solo si hace falta.
   */
  private readonly carga = crearCargaRemota<TarjetasCargadas>(() =>
    this.api.configuracion().pipe(
      tap((config) => {
        if (config !== null) {
          void this.prepararOpenpay(config);
        }
      }),
      switchMap((config) =>
        config === null
          ? of<TarjetasCargadas>({ config, tarjetas: [] })
          : this.api.listar().pipe(map((tarjetas) => ({ config, tarjetas }))),
      ),
    ),
  );

  protected readonly datos = this.carga.datos;
  protected readonly cargando = this.carga.cargando;
  protected readonly error = this.carga.error;

  /** Estado de Openpay.js; el botón "Guardar tarjeta" espera a que esté listo. */
  protected readonly lector = signal<EstadoLector>('preparando');

  // --- agregar ------------------------------------------------------------------------------------------

  protected readonly guardando = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);

  // --- borrar -------------------------------------------------------------------------------------------

  protected readonly dialogoAbierto = signal(false);
  /** La tarjeta del diálogo (se conserva al cerrar para su animación de salida). */
  protected readonly objetivo = signal<Tarjeta | null>(null);
  protected readonly borrando = signal(false);

  constructor() {
    this.cargar();
  }

  protected cargar(): void {
    this.carga.cargar();
  }

  /** Carga los scripts de Openpay y los configura; un fallo deja el aviso y permite reintentar al enviar. */
  private async prepararOpenpay(config: ConfigTarjetas): Promise<void> {
    if (this.lector() === 'listo') {
      return;
    }
    this.lector.set('preparando');
    try {
      await this.openpay.preparar(config);
      this.lector.set('listo');
    } catch {
      this.lector.set('error');
      this.aviso.set({
        tipo: 'error',
        titulo: 'No se pudo preparar el formulario',
        mensaje: MENSAJE_OPENPAY_NO_CARGO,
      });
    }
  }

  /**
   * Crea el token con Openpay.js y lo envía a cartera. Los datos de la tarjeta solo existen en los campos del
   * formulario: se borran en `finally`, haya salido bien o mal el intento.
   */
  protected async guardar(config: ConfigTarjetas): Promise<void> {
    if (this.guardando()) {
      return;
    }
    this.guardando.set(true);
    this.aviso.set(null);
    let guardada = false;
    try {
      // Si la carga inicial de Openpay.js falló, el envío la reintenta (el servicio descarta la carga fallida).
      await this.openpay.preparar(config);
      this.lector.set('listo');
      const deviceSessionId = this.openpay.sesionDispositivo(ID_FORMULARIO_TARJETA);
      const tokenId = await this.openpay.crearToken(ID_FORMULARIO_TARJETA);
      await firstValueFrom(this.api.guardar({ tokenId, deviceSessionId }));
      guardada = true;
      this.aviso.set({
        tipo: 'exito',
        titulo: MENSAJE_TARJETA_GUARDADA,
        mensaje: 'Ya puede usarla para pagar sus cuotas.',
      });
    } catch (fallo: unknown) {
      this.aviso.set({
        tipo: 'error',
        titulo: 'No se pudo guardar la tarjeta',
        mensaje: this.mensajeDeFallo(fallo),
      });
      // Si falló la llamada a cartera no se sabe si la tarjeta llegó a guardarse: la lista lo aclara.
      if (esApiError(fallo)) {
        this.cargar();
      }
    } finally {
      this.formulario()?.limpiar(guardada);
      this.guardando.set(false);
    }
    if (guardada) {
      this.cargar();
    }
  }

  /** El texto para el cliente según de dónde vino el fallo; ninguno incluye datos de la tarjeta. */
  private mensajeDeFallo(fallo: unknown): string {
    if (fallo instanceof ErrorTarjetaOpenpay) {
      return fallo.mensaje;
    }
    if (fallo instanceof ErrorCargaOpenpay) {
      return MENSAJE_OPENPAY_NO_CARGO;
    }
    if (esApiError(fallo)) {
      return fallo.mensaje;
    }
    return MENSAJE_ERROR_INESPERADO;
  }

  // --- borrar -------------------------------------------------------------------------------------------

  protected pedirBorrar(tarjeta: Tarjeta): void {
    this.objetivo.set(tarjeta);
    this.dialogoAbierto.set(true);
  }

  /** El diálogo pidió abrirse o cerrarse; mientras se borra no se puede cerrar. */
  protected alCambiarDialogo(abierto: boolean): void {
    if (!this.borrando()) {
      this.dialogoAbierto.set(abierto);
    }
  }

  protected confirmarBorrado(): void {
    const tarjeta = this.objetivo();
    if (tarjeta === null || this.borrando()) {
      return;
    }
    this.borrando.set(true);
    this.aviso.set(null);
    this.api
      .borrar(tarjeta.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.terminarBorrado();
          this.aviso.set({
            tipo: 'exito',
            titulo: MENSAJE_TARJETA_BORRADA,
            mensaje: 'La tarjeta ya no está guardada.',
          });
        },
        error: (fallo: unknown) => {
          this.terminarBorrado();
          this.aviso.set({
            tipo: 'error',
            titulo: 'No se pudo borrar la tarjeta',
            mensaje: this.mensajeDeFallo(fallo),
          });
        },
      });
  }

  /** Cierra el diálogo y recarga la lista, tanto si se borró como si el servidor no la encontró. */
  private terminarBorrado(): void {
    this.borrando.set(false);
    this.dialogoAbierto.set(false);
    this.cargar();
  }
}
