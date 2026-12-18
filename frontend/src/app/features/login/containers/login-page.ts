import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';

import { LoginService } from '@/core/auth/login.service';
import { returnUrlSeguro, rutaInicio } from '@/core/auth/rutas-inicio';
import { CredencialesLogin } from '@/core/auth/sesion.model';
import { esApiError, MENSAJE_ERROR_INESPERADO } from '@/core/http/api-error';
import { ZardCardImports } from '@/shared/components/card';

import { LoginFormComponent } from '../components/login-form';

/**
 * Página de ingreso (`/ingresar`) — contenedor: llama al servicio de login y decide a dónde ir.
 *
 * Destino después de ingresar: el `returnUrl` de la dirección (lo pone el guard o el interceptor cuando
 * mandan al usuario al ingreso) si es una ruta interna; si no, la pantalla de inicio de su rol.
 *
 * `returnUrl` llega como `input()` gracias a `withComponentInputBinding()`: el router asigna los
 * parámetros de la URL directamente a las entradas del componente (sin `ActivatedRoute`).
 */
@Component({
  selector: 'app-login-page',
  imports: [LoginFormComponent, ...ZardCardImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="mx-auto w-full max-w-md py-4 md:py-10" aria-labelledby="titulo-login">
      <z-card>
        <z-card-header>
          <z-card-title id="titulo-login" class="font-display text-xl" zTitle="Ingrese a CrediYa" />
          <z-card-description
            zDescription="Use su usuario y su clave para ver sus solicitudes y créditos."
          />
        </z-card-header>
        <z-card-content>
          <app-login-form
            [enviando]="enviando()"
            [mensajeError]="mensajeError()"
            (ingresar)="ingresar($event)"
          />
        </z-card-content>
      </z-card>
    </section>
  `,
})
export class LoginPage {
  /** Ruta a la que volver después del ingreso (parámetro de consulta `returnUrl`). */
  readonly returnUrl = input<string>();

  private readonly login = inject(LoginService);
  private readonly router = inject(Router);

  protected readonly enviando = signal(false);
  protected readonly mensajeError = signal<string | null>(null);

  protected ingresar(credenciales: CredencialesLogin): void {
    if (this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.mensajeError.set(null);

    this.login.ingresar(credenciales).subscribe({
      next: (respuesta) => {
        const destino = returnUrlSeguro(this.returnUrl()) ?? rutaInicio(respuesta.rol);
        void this.router.navigateByUrl(destino);
      },
      error: (error: unknown) => {
        this.enviando.set(false);
        this.mensajeError.set(esApiError(error) ? error.mensaje : MENSAJE_ERROR_INESPERADO);
      },
    });
  }
}
