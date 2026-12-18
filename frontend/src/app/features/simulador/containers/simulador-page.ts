import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { RUTA_LOGIN } from '@/core/auth/rutas-inicio';
import { ROL } from '@/core/auth/sesion.model';
import { SessionStore } from '@/core/auth/session.store';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardCardImports } from '@/shared/components/card';
import { EncabezadoPaginaComponent } from '@/shared/ui/encabezado-pagina';
import { formatearDinero } from '@/shared/ui/dinero.pipe';

import { ProyeccionAmortizacionComponent } from '../components/proyeccion-amortizacion';
import { AccionSolicitud, ResultadoCuponComponent } from '../components/resultado-cupon';
import { SimuladorControlesComponent } from '../components/simulador-controles';
import { crearSimulacionEnVivo } from '../data-access/simulacion-en-vivo';
import { PARAMETROS_INICIALES, ParametrosSimulacion } from '../models/simulacion.model';

/**
 * Página del simulador (`/`, pública) — contenedor: posee el estado y habla con la API.
 *
 * Flujo: `monto` y `plazo` son signals que los controles modifican; `crearSimulacionEnVivo` observa los
 * cambios, espera 500 ms de calma, cancela la consulta anterior y maneja la espera de un 429
 * (`LIMITE_EXCEDIDO`). La misma lógica alimenta la cuota estimada del formulario de solicitud.
 *
 * Funciona igual con y sin sesión; solo cambia el destino del botón "Solicitar este crédito".
 */
@Component({
  selector: 'app-simulador-page',
  imports: [
    ZardAlertComponent,
    ZardButtonComponent,
    EncabezadoPaginaComponent,
    SimuladorControlesComponent,
    ResultadoCuponComponent,
    ProyeccionAmortizacionComponent,
    ...ZardCardImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-encabezado-pagina
      titulo="Simule su crédito"
      descripcion="Elija el monto y el plazo y vea su cuota al instante. No necesita ingresar."
    />

    <div class="grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] lg:items-start">
      <z-card>
        <z-card-header>
          <z-card-title class="font-display text-lg" zTitle="Su crédito" />
          <z-card-description zDescription="Mueva los controles: el resultado se actualiza solo." />
        </z-card-header>
        <z-card-content>
          <app-simulador-controles
            [monto]="monto()"
            [plazo]="plazo()"
            (montoCambia)="monto.set($event)"
            (plazoCambia)="plazo.set($event)"
          />
        </z-card-content>
      </z-card>

      <div>
        @if (error(); as fallo) {
          @if (enEspera()) {
            <z-alert
              zRole="status"
              zTitle="Alcanzó el límite de simulaciones"
              [zDescription]="mensajeEspera()"
            />
          } @else {
            <z-alert
              zType="destructive"
              zRole="alert"
              zTitle="No fue posible simular"
              [zDescription]="fallo.mensaje"
            />
            <button z-button zType="outline" class="mt-3 h-10" type="button" (click)="reintentar()">
              Intentar de nuevo
            </button>
          }
        } @else {
          <app-resultado-cupon
            [simulacion]="simulacion()"
            [cargando]="cargando()"
            [solicitud]="solicitud()"
          />
        }
        <!-- Región "polite": un lector de pantalla anuncia el resultado cuando cambia, sin interrumpir. -->
        <p class="sr-only" aria-live="polite" aria-atomic="true">{{ anuncio() }}</p>
      </div>
    </div>

    @if (simulacion(); as s) {
      <div class="mt-8">
        <app-proyeccion-amortizacion [simulacion]="s" />
      </div>
    }
  `,
})
export class SimuladorPage {
  private readonly sesion = inject(SessionStore);
  private readonly router = inject(Router);

  protected readonly monto = signal(PARAMETROS_INICIALES.monto);
  protected readonly plazo = signal(PARAMETROS_INICIALES.plazo);

  private readonly enVivo = crearSimulacionEnVivo(
    computed<ParametrosSimulacion>(() => ({ monto: this.monto(), plazo: this.plazo() })),
  );
  protected readonly simulacion = this.enVivo.simulacion;
  protected readonly cargando = this.enVivo.cargando;
  protected readonly error = this.enVivo.error;
  protected readonly enEspera = this.enVivo.enEspera;
  protected readonly mensajeEspera = this.enVivo.mensajeEspera;

  protected readonly anuncio = computed(() => {
    const s = this.simulacion();
    return s
      ? `Cuota mensual de ${formatearDinero(s.cuotaMensual)} durante ${s.plazoMeses} meses. ` +
          `Total a pagar ${formatearDinero(s.totalAPagar)}.`
      : '';
  });

  /**
   * Destino del botón "Solicitar este crédito":
   *  - sin sesión → ingreso, con `returnUrl` apuntando a `/solicitudes/nueva?monto=..&plazo=..`;
   *  - cliente → `/solicitudes/nueva?monto=..&plazo=..` (el formulario de solicitud se prellena con esos valores);
   *  - analista → ninguno (los analistas no solicitan créditos).
   */
  protected readonly solicitud = computed<AccionSolicitud | null>(() => {
    const rol = this.sesion.rol();
    if (rol === ROL.ANALISTA) {
      return null;
    }
    const base = this.simulacion();
    const queryParams = {
      monto: base?.monto ?? this.monto(),
      plazo: base?.plazoMeses ?? this.plazo(),
    };
    if (rol === ROL.CLIENTE) {
      return { ruta: '/solicitudes/nueva', queryParams };
    }
    const destino = this.router.serializeUrl(
      this.router.createUrlTree(['/solicitudes/nueva'], { queryParams }),
    );
    return { ruta: RUTA_LOGIN, queryParams: { returnUrl: destino } };
  });

  protected reintentar(): void {
    this.enVivo.reintentar();
  }
}
