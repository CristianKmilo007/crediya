import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { CredencialesLogin } from '@/core/auth/sesion.model';
import { ZardAlertComponent } from '@/shared/components/alert';
import { ZardButtonComponent } from '@/shared/components/button';
import { ZardFieldImports } from '@/shared/components/field';
import { ZardInputComponent } from '@/shared/components/input';

/** Máximos que acepta el servicio de login (`LoginRequest`); validarlos aquí evita un 400 innecesario. */
const MAXIMO_USUARIO = 50;
const MAXIMO_CLAVE = 72;
/** Rechaza valores vacíos o solo de espacios, igual que `@NotBlank` en el servicio. */
const NO_EN_BLANCO = /\S/;

/**
 * Formulario de ingreso (presentacional): Usuario y Clave con validación, y un botón con estado de espera.
 *
 * Es un Reactive Form tipado: `NonNullableFormBuilder` produce controles `FormControl<string>` (nunca
 * `null`), así `form.getRawValue()` ya tiene el tipo `{ usuario: string; clave: string }`.
 * Equivalente en React: React Hook Form con un esquema; aquí las reglas son los `Validators` de Angular.
 *
 * No sabe nada de HTTP ni de rutas: recibe `enviando` y `mensajeError` y emite `ingresar` con las
 * credenciales. El contenedor (`LoginPage`) hace el resto.
 */
@Component({
  selector: 'app-login-form',
  imports: [
    ReactiveFormsModule,
    ZardAlertComponent,
    ZardButtonComponent,
    ZardInputComponent,
    ...ZardFieldImports,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form [formGroup]="form" (ngSubmit)="enviar()" novalidate class="flex flex-col gap-5">
      @if (mensajeError(); as mensaje) {
        <z-alert
          zType="destructive"
          zRole="alert"
          zTitle="No fue posible ingresar"
          [zDescription]="mensaje"
        />
      }

      <z-field>
        <label z-field-label for="login-usuario">Usuario</label>
        <input
          z-input
          id="login-usuario"
          class="h-11"
          formControlName="usuario"
          autocomplete="username"
          autocapitalize="none"
          spellcheck="false"
          [attr.aria-invalid]="mostrarError('usuario')"
          [attr.aria-describedby]="mostrarError('usuario') ? 'login-usuario-error' : null"
        />
        @if (mostrarError('usuario')) {
          <z-field-error id="login-usuario-error">Ingrese su usuario.</z-field-error>
        }
      </z-field>

      <z-field>
        <label z-field-label for="login-clave">Clave</label>
        <input
          z-input
          id="login-clave"
          class="h-11"
          type="password"
          formControlName="clave"
          autocomplete="current-password"
          [attr.aria-invalid]="mostrarError('clave')"
          [attr.aria-describedby]="mostrarError('clave') ? 'login-clave-error' : null"
        />
        @if (mostrarError('clave')) {
          <z-field-error id="login-clave-error">Ingrese su clave.</z-field-error>
        }
      </z-field>

      <button
        z-button
        type="submit"
        class="h-11 text-base"
        [zLoading]="enviando()"
        [attr.aria-busy]="enviando()"
      >
        {{ enviando() ? 'Ingresando…' : 'Ingresar' }}
      </button>
    </form>
  `,
})
export class LoginFormComponent {
  /** `true` mientras la petición de login está en curso. */
  readonly enviando = input(false);
  /** Mensaje de la API (p. ej. de `CREDENCIALES_INVALIDAS`) para mostrar en la alerta; `null` si no hay error. */
  readonly mensajeError = input<string | null>(null);
  /** Credenciales ya validadas y sin espacios sobrantes en el usuario. */
  readonly ingresar = output<CredencialesLogin>();

  private readonly fb = inject(NonNullableFormBuilder);

  protected readonly form = this.fb.group({
    usuario: [
      '',
      [Validators.required, Validators.pattern(NO_EN_BLANCO), Validators.maxLength(MAXIMO_USUARIO)],
    ],
    clave: [
      '',
      [Validators.required, Validators.pattern(NO_EN_BLANCO), Validators.maxLength(MAXIMO_CLAVE)],
    ],
  });

  /** El error se muestra después de tocar el campo o de intentar enviar, no mientras se escribe por primera vez. */
  protected mostrarError(campo: 'usuario' | 'clave'): boolean {
    const control = this.form.controls[campo];
    return control.invalid && (control.touched || control.dirty);
  }

  protected enviar(): void {
    if (this.enviando()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { usuario, clave } = this.form.getRawValue();
    this.ingresar.emit({ usuario: usuario.trim(), clave });
  }
}
