import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder } from '@angular/forms';
import { Router } from '@angular/router';
import { map } from 'rxjs';

import { ApiError, esApiError, MENSAJE_ERROR_INESPERADO } from '@/core/http/api-error';
import { crearSimulacionEnVivo } from '@/features/simulador/data-access/simulacion-en-vivo';
import { montoValido, plazoValido } from '@/features/simulador/models/simulacion.model';
import { ZardCardImports } from '@/shared/components/card';
import { ZardSonnerService } from '@/shared/components/sonner';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';
import { aNumero, aTexto } from '@/shared/ui/numero-con-miles.directive';

import { EstimacionCuotaComponent } from '../components/estimacion-cuota';
import { SolicitudFormComponent } from '../components/solicitud-form';
import { SolicitudesApi } from '../data-access/solicitudes.api';
import { crearFormularioSolicitud } from '../models/solicitud-form';
import {
  CampoSolicitud,
  NuevaSolicitud,
  repartirDetalles,
  valoresIniciales,
} from '../models/solicitud.model';

/** Aviso que se muestra al enviar la solicitud con éxito. */
export const MENSAJE_SOLICITUD_ENVIADA =
  'Solicitud enviada. Le avisaremos cuando un analista la revise.';

/**
 * Página "Nueva solicitud" (`/solicitudes/nueva`, rol CLIENTE) — contenedor: posee el formulario, la
 * cuota estimada y el envío.
 *
 *  - Prellenado: `?monto=&plazo=` (los pone el botón "Solicitar este crédito" del simulador) llegan como
 *    `input()` gracias a `withComponentInputBinding()`. Solo se aceptan enteros dentro de los rangos de
 *    negocio; un valor inválido se ignora y el campo queda vacío.
 *  - Cuota estimada: cada vez que monto y plazo son válidos se consulta `GET /api/simulaciones` con la
 *    misma lógica del simulador (espera de 500 ms, cancelación y pausa por 429). Con los ingresos que
 *    escribió el cliente se calcula qué parte representa la cuota y se advierte si pasa del 30 %.
 *  - Envío: `POST /api/solicitudes`. Los errores 400 por campo se muestran junto al campo; los demás, en
 *    una alerta. Al terminar bien se vuelve a "Mis solicitudes" con un aviso.
 *
 * Equivalente en React: un componente de página con React Hook Form, un `useQuery` con debounce para la
 * cuota y un `useMutation` para el envío.
 */
@Component({
  selector: 'app-solicitud-nueva-page',
  imports: [
    EncabezadoPaginaComponent,
    SolicitudFormComponent,
    EstimacionCuotaComponent,
    ...ZardCardImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Nueva solicitud"
      descripcion="Indique cuánto necesita y en cuánto tiempo. Un analista revisará su solicitud."
    />

    <z-card class="mx-auto max-w-xl">
      <z-card-header>
        <z-card-title class="font-display text-lg" zTitle="Datos de la solicitud" />
        <z-card-description zDescription="Todos los campos son obligatorios." />
      </z-card-header>
      <z-card-content>
        <app-solicitud-form
          [form]="form"
          [enviando]="enviando()"
          [erroresServidor]="erroresServidor()"
          [mensajeError]="mensajeError()"
          (enviar)="enviar($event)"
        >
          <app-estimacion-cuota
            [simulacion]="enVivo.simulacion()"
            [cargando]="enVivo.cargando()"
            [error]="enVivo.error()"
            [enEspera]="enVivo.enEspera()"
            [mensajeEspera]="enVivo.mensajeEspera()"
            [ingresos]="ingresos()"
            (reintentar)="enVivo.reintentar()"
          />
        </app-solicitud-form>
      </z-card-content>
    </z-card>
  `,
})
export class SolicitudNuevaPage implements OnInit {
  /** Monto sugerido (parámetro de consulta `monto`); llega como texto. */
  readonly monto = input<string>();
  /** Plazo sugerido en meses (parámetro de consulta `plazo`); llega como texto. */
  readonly plazo = input<string>();

  private readonly api = inject(SolicitudesApi);
  private readonly router = inject(Router);
  private readonly sonner = inject(ZardSonnerService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly form = crearFormularioSolicitud(inject(NonNullableFormBuilder));

  protected readonly enviando = signal(false);
  protected readonly erroresServidor = signal<Partial<Record<CampoSolicitud, string>>>({});
  protected readonly mensajeError = signal<string | null>(null);

  /** Valores actuales del formulario como números (`null` si el campo está vacío o no es un número). */
  private readonly valores = toSignal(this.form.valueChanges.pipe(map(() => this.leerValores())), {
    initialValue: this.leerValores(),
  });

  /** Monto y plazo para consultar la cuota; `null` mientras alguno no sea válido (no se consulta nada). */
  private readonly parametros = computed(() => {
    const { monto, plazoMeses } = this.valores();
    return monto !== null && plazoMeses !== null && montoValido(monto) && plazoValido(plazoMeses)
      ? { monto, plazo: plazoMeses }
      : null;
  });

  protected readonly enVivo = crearSimulacionEnVivo(this.parametros);

  /** Ingresos escritos, o `null` si están vacíos o no son un número positivo. */
  protected readonly ingresos = computed(() => {
    const { ingresosMensuales } = this.valores();
    return ingresosMensuales !== null && Number.isFinite(ingresosMensuales) && ingresosMensuales > 0
      ? ingresosMensuales
      : null;
  });

  constructor() {
    // Si el usuario corrige un campo, los errores que había devuelto el servidor ya no aplican.
    this.form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.erroresServidor.set({});
      this.mensajeError.set(null);
    });
  }

  /** Los `input()` ya están asignados en `ngOnInit`: aquí se prellena el formulario. */
  ngOnInit(): void {
    const { monto, plazoMeses } = valoresIniciales(this.monto(), this.plazo());
    this.form.patchValue({ monto: aTexto(monto), plazoMeses: aTexto(plazoMeses) });
  }

  private leerValores() {
    const { monto, plazoMeses, ingresosMensuales } = this.form.getRawValue();
    return {
      monto: aNumero(monto),
      plazoMeses: aNumero(plazoMeses),
      ingresosMensuales: aNumero(ingresosMensuales),
    };
  }

  protected enviar(solicitud: NuevaSolicitud): void {
    if (this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.erroresServidor.set({});
    this.mensajeError.set(null);

    this.api.crear(solicitud).subscribe({
      next: () => {
        this.sonner.success(MENSAJE_SOLICITUD_ENVIADA);
        void this.router.navigateByUrl('/solicitudes');
      },
      error: (fallo: unknown) => {
        this.enviando.set(false);
        this.mostrarError(fallo);
      },
    });
  }

  /**
   * Un 400 con `detalles` por campo se muestra junto a cada campo; los detalles que no nombran un campo
   * y cualquier otro error (422 de negocio, red caída, 500) van a la alerta general.
   */
  private mostrarError(fallo: unknown): void {
    if (!esApiError(fallo)) {
      this.mensajeError.set(MENSAJE_ERROR_INESPERADO);
      return;
    }
    const { porCampo, generales } = repartirDetalles(fallo.detalles);
    this.erroresServidor.set(porCampo);
    this.mensajeError.set(this.textoGeneral(fallo, generales, Object.keys(porCampo).length > 0));
  }

  private textoGeneral(
    fallo: ApiError,
    generales: string[],
    hayErroresDeCampo: boolean,
  ): string | null {
    if (generales.length > 0) {
      return generales.join(' ');
    }
    return hayErroresDeCampo ? null : fallo.mensaje;
  }
}
