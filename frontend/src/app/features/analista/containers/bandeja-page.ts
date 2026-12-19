import { ChangeDetectionStrategy, Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { map } from 'rxjs';

import { esApiError, esErrorDeConexion, MENSAJE_ERROR_INESPERADO } from '@/core/http/api-error';
import { crearCargaRemota } from '@/core/http/carga-remota';
import { Solicitud } from '@/features/solicitudes/models/solicitud.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardEmptyComponent } from '@/shared/components/empty';
import { ZardSkeletonComponent } from '@/shared/components/skeleton';
import { ZardSonnerService } from '@/shared/components/sonner';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';

import { AprobarDialogoComponent } from '../components/aprobar-dialogo';
import { BandejaFiltroComponent } from '../components/bandeja-filtro';
import { BandejaListaComponent } from '../components/bandeja-lista';
import { RechazoDialogoComponent } from '../components/rechazo-dialogo';
import { BandejaApi } from '../data-access/bandeja.api';
import {
  CODIGO_CAPACIDAD_INSUFICIENTE,
  CODIGO_CONFLICTO_CONCURRENCIA,
  CODIGO_DATOS_INVALIDOS,
  CODIGO_ESTADO_INVALIDO,
  FILTRO_INICIAL,
  FiltroBandeja,
  ordenarBandeja,
  VACIO_POR_FILTRO,
} from '../models/bandeja.model';

/** Avisos al analista; son constantes para que las pruebas y la pantalla digan lo mismo. */
export const MENSAJE_SOLICITUD_APROBADA =
  'Solicitud aprobada. El cliente verá su crédito en unos segundos.';
export const MENSAJE_SOLICITUD_RECHAZADA = 'Solicitud rechazada.';
export const MENSAJE_YA_RESUELTA = 'Esta solicitud ya fue resuelta.';
export const MENSAJE_CAMBIO_CONCURRENTE =
  'La solicitud cambió mientras la revisaba; la lista se actualizó.';

/** Alerta de la página con el resultado de una acción que el servidor no aceptó. */
interface AlertaAccion {
  titulo: string;
  mensaje: string;
}

/** Lo que devuelve la carga: la lista y el filtro con el que se pidió (para no mostrar una lista ajena). */
interface BandejaCargada {
  filtro: FiltroBandeja;
  solicitudes: Solicitud[];
}

/**
 * Página "Bandeja de solicitudes" (`/analista`, rol ANALISTA) — contenedor.
 *
 *  1. **Filtro y carga.** Un toggle-group elige el estado (Pendientes por defecto). Cambiarlo vuelve a pedir
 *     `GET /api/solicitudes?estado=` con `crearCargaRemota`, que cancela la petición anterior: una respuesta
 *     lenta de un filtro viejo nunca pisa la del nuevo. Además la lista solo se muestra si corresponde al
 *     filtro vigente (mientras llega la nueva, esqueletos), así el analista nunca ve "Aprobar" sobre filas
 *     de otro estado.
 *  2. **Aprobar.** Un alert-dialog confirma; la petición no lleva cuerpo. Con éxito, aviso y recarga.
 *  3. **Rechazar.** Un dialog con el motivo (obligatorio, hasta 500 caracteres).
 *  4. **Errores de las acciones** (los dos diálogos comparten el tratamiento):
 *     - de conexión: el diálogo sigue abierto y ofrece "Reintentar". Si el analista lo cierra, la lista se
 *       recarga para comprobar si la acción llegó;
 *     - 409 `ESTADO_INVALIDO` / `CONFLICTO_CONCURRENCIA`: aviso informativo y recarga (otra persona ya
 *       resolvió o cambió la solicitud);
 *     - 422 `CAPACIDAD_DE_PAGO_INSUFICIENTE`: una alerta explica la regla del 30 % y se recarga;
 *     - 400 `DATOS_INVALIDOS` al rechazar: el diálogo muestra los detalles;
 *     - cualquier otro: alerta con el mensaje del servidor y recarga.
 *
 * Equivalente en React: un componente de página con un `useQuery` (con el filtro en la clave) y dos
 * `useMutation`; la recarga tras cada acción es un `invalidateQueries`.
 */
@Component({
  selector: 'app-bandeja-page',
  imports: [
    ZardAlertComponent,
    ZardButtonComponent,
    ZardEmptyComponent,
    ZardSkeletonComponent,
    EncabezadoPaginaComponent,
    AprobarDialogoComponent,
    BandejaFiltroComponent,
    BandejaListaComponent,
    RechazoDialogoComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Bandeja de solicitudes"
      descripcion="Revise las solicitudes de crédito y apruebe o rechace las pendientes."
    />

    <div class="mb-4">
      <app-bandeja-filtro [filtro]="filtro()" (cambiar)="cambiarFiltro($event)" />
    </div>

    @if (alerta(); as aviso) {
      <z-alert
        class="mb-4"
        zType="destructive"
        zRole="alert"
        [zTitle]="aviso.titulo"
        [zDescription]="aviso.mensaje"
      />
    }

    @if (error(); as fallo) {
      <z-alert
        zType="destructive"
        zRole="alert"
        zTitle="No fue posible cargar las solicitudes"
        [zDescription]="fallo.mensaje"
      />
      <button z-button zType="outline" class="mt-3 h-10" type="button" (click)="cargar()">
        Reintentar
      </button>
    }

    @if (solicitudes(); as lista) {
      @if (lista.length === 0) {
        <z-empty [zTitle]="vacio().titulo" [zDescription]="vacio().descripcion" />
      } @else {
        <app-bandeja-lista
          [solicitudes]="lista"
          [bloqueada]="enviando() || cargando()"
          (aprobar)="pedirAprobar($event)"
          (rechazar)="pedirRechazo($event)"
        />
      }
    } @else if (cargando()) {
      <div class="flex flex-col gap-3" role="status" aria-busy="true">
        <span class="sr-only">Cargando las solicitudes…</span>
        @for (fila of esqueletos; track fila) {
          <z-skeleton class="h-16 w-full" />
        }
      </div>
    }

    <app-aprobar-dialogo
      [abierto]="aprobarAbierto()"
      (abiertoChange)="alCambiarDialogo('aprobar', $event)"
      [solicitud]="objetivo()"
      [enviando]="enviando()"
      [error]="errorDeConexion()"
      (confirmar)="confirmarAprobacion()"
    />
    <app-rechazo-dialogo
      [abierto]="rechazoAbierto()"
      (abiertoChange)="alCambiarDialogo('rechazar', $event)"
      [solicitud]="objetivo()"
      [enviando]="enviando()"
      [error]="errorDeConexion()"
      [detalles]="detallesDelServidor()"
      (rechazar)="confirmarRechazo($event)"
    />
  `,
})
export class BandejaPage {
  private readonly api = inject(BandejaApi);
  private readonly sonner = inject(ZardSonnerService);
  private readonly destroyRef = inject(DestroyRef);

  // --- filtro y lista -----------------------------------------------------------------------------------

  protected readonly filtro = signal<FiltroBandeja>(FILTRO_INICIAL);

  private readonly carga = crearCargaRemota<BandejaCargada>(() => {
    // El filtro se lee al lanzar la petición y viaja con la respuesta, para saber a cuál pertenece.
    const filtro = this.filtro();
    return this.api.listar(filtro).pipe(map((solicitudes) => ({ filtro, solicitudes })));
  });

  /** La lista ordenada, solo si pertenece al filtro vigente; `null` mientras llega la del filtro nuevo. */
  protected readonly solicitudes = computed(() => {
    const cargada = this.carga.datos();
    return cargada !== null && cargada.filtro === this.filtro()
      ? ordenarBandeja(cargada.solicitudes, cargada.filtro)
      : null;
  });
  protected readonly cargando = this.carga.cargando;
  protected readonly error = this.carga.error;
  protected readonly vacio = computed(() => VACIO_POR_FILTRO[this.filtro()]);
  /** Tres filas de relleno mientras llega la primera respuesta. */
  protected readonly esqueletos = [1, 2, 3];

  // --- acciones -----------------------------------------------------------------------------------------

  protected readonly aprobarAbierto = signal(false);
  protected readonly rechazoAbierto = signal(false);
  /** La solicitud sobre la que trabaja el diálogo abierto (se conserva al cerrar para su animación de salida). */
  protected readonly objetivo = signal<Solicitud | null>(null);
  protected readonly enviando = signal(false);
  /** Error de conexión de la acción en curso: mantiene abierto el diálogo con "Reintentar". */
  protected readonly errorDeConexion = signal<string | null>(null);
  /** Detalles de un 400 `DATOS_INVALIDOS` al rechazar. */
  protected readonly detallesDelServidor = signal<readonly string[]>([]);
  /** Resultado que el servidor no aceptó, mostrado como alerta de la página. */
  protected readonly alerta = signal<AlertaAccion | null>(null);

  constructor() {
    this.carga.cargar();
  }

  protected cargar(): void {
    this.carga.cargar();
  }

  protected cambiarFiltro(nuevo: FiltroBandeja): void {
    if (nuevo === this.filtro()) {
      return;
    }
    this.filtro.set(nuevo);
    this.alerta.set(null);
    this.carga.cargar();
  }

  protected pedirAprobar(solicitud: Solicitud): void {
    if (this.preparar(solicitud)) {
      this.aprobarAbierto.set(true);
    }
  }

  protected pedirRechazo(solicitud: Solicitud): void {
    if (this.preparar(solicitud)) {
      this.rechazoAbierto.set(true);
    }
  }

  private preparar(solicitud: Solicitud): boolean {
    if (this.enviando()) {
      return false;
    }
    this.objetivo.set(solicitud);
    this.errorDeConexion.set(null);
    this.detallesDelServidor.set([]);
    this.alerta.set(null);
    return true;
  }

  /**
   * El analista cerró un diálogo (Cancelar o Escape; nunca mientras viaja la petición). Si lo cerró tras un
   * error de conexión no se sabe si la acción llegó: se recarga la lista para comprobarlo.
   */
  protected alCambiarDialogo(cual: 'aprobar' | 'rechazar', abierto: boolean): void {
    (cual === 'aprobar' ? this.aprobarAbierto : this.rechazoAbierto).set(abierto);
    if (!abierto && this.errorDeConexion() !== null) {
      this.errorDeConexion.set(null);
      this.carga.cargar();
    }
  }

  protected confirmarAprobacion(): void {
    const solicitud = this.objetivo();
    if (!solicitud || this.enviando()) {
      return;
    }
    this.empezarEnvio();
    this.api
      .aprobar(solicitud.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.alExito(MENSAJE_SOLICITUD_APROBADA),
        error: (fallo: unknown) => this.alFallar(fallo, solicitud, 'aprobar'),
      });
  }

  protected confirmarRechazo(motivo: string): void {
    const solicitud = this.objetivo();
    if (!solicitud || this.enviando()) {
      return;
    }
    this.empezarEnvio();
    this.api
      .rechazar(solicitud.id, motivo)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.alExito(MENSAJE_SOLICITUD_RECHAZADA),
        error: (fallo: unknown) => this.alFallar(fallo, solicitud, 'rechazar'),
      });
  }

  private empezarEnvio(): void {
    this.enviando.set(true);
    this.errorDeConexion.set(null);
    this.detallesDelServidor.set([]);
  }

  private alExito(mensaje: string): void {
    this.enviando.set(false);
    this.cerrarDialogos();
    this.sonner.success(mensaje);
    this.carga.cargar();
  }

  private alFallar(fallo: unknown, solicitud: Solicitud, accion: 'aprobar' | 'rechazar'): void {
    this.enviando.set(false);
    if (!esApiError(fallo)) {
      this.cerrarDialogos();
      this.alerta.set({ titulo: this.tituloDeFallo(accion), mensaje: MENSAJE_ERROR_INESPERADO });
      this.carga.cargar();
      return;
    }
    // Sin conexión no se sabe si la acción llegó: el diálogo sigue abierto para reintentar.
    if (esErrorDeConexion(fallo)) {
      this.errorDeConexion.set(fallo.mensaje);
      return;
    }
    // Un motivo que el servidor rechazó: el diálogo sigue abierto para corregirlo.
    if (accion === 'rechazar' && fallo.codigo === CODIGO_DATOS_INVALIDOS) {
      this.detallesDelServidor.set(fallo.detalles.length > 0 ? fallo.detalles : [fallo.mensaje]);
      return;
    }

    this.cerrarDialogos();
    switch (fallo.codigo) {
      case CODIGO_ESTADO_INVALIDO:
        this.sonner.info(MENSAJE_YA_RESUELTA);
        break;
      case CODIGO_CONFLICTO_CONCURRENCIA:
        this.sonner.info(MENSAJE_CAMBIO_CONCURRENTE);
        break;
      case CODIGO_CAPACIDAD_INSUFICIENTE:
        this.alerta.set({
          titulo: 'No se pudo aprobar la solicitud',
          mensaje:
            `La cuota de la solicitud de ${solicitud.clienteId} supera el 30 % de sus ingresos mensuales ` +
            'declarados. La política de crédito solo permite aprobar cuotas de hasta ese límite; ' +
            'puede rechazar la solicitud. La lista se actualizó.',
        });
        break;
      default:
        this.alerta.set({ titulo: this.tituloDeFallo(accion), mensaje: fallo.mensaje });
    }
    this.carga.cargar();
  }

  private tituloDeFallo(accion: 'aprobar' | 'rechazar'): string {
    return accion === 'aprobar'
      ? 'No se pudo aprobar la solicitud'
      : 'No se pudo rechazar la solicitud';
  }

  private cerrarDialogos(): void {
    this.aprobarAbierto.set(false);
    this.rechazoAbierto.set(false);
    this.errorDeConexion.set(null);
    this.detallesDelServidor.set([]);
  }
}
