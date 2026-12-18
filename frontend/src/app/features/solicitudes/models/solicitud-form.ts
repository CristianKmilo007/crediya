import {
  AbstractControl,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ValidationErrors,
  Validators,
} from '@angular/forms';

import { RANGO_MONTO, RANGO_PLAZO } from '@/features/simulador/models/simulacion.model';
import { formatearDinero } from '@/shared/ui/dinero.pipe';

import { CampoSolicitud, INGRESOS_MAXIMOS } from './solicitud.model';

/**
 * Formulario tipado de la solicitud. Cada control guarda el TEXTO del campo (`''` si está vacío), no un
 * número: el `input` de Zard UI entrega siempre `target.value`, que es un `string` incluso en un campo
 * `type="number"`. Tipar los controles como `number` sería mentir; los números salen de `aNumero()`.
 */
export type FormularioSolicitud = FormGroup<Record<CampoSolicitud, FormControl<string>>>;

/** Falla si el valor escrito no es un número entero (los pesos y los meses se piden sin decimales). */
function entero(control: AbstractControl<string>): ValidationErrors | null {
  const numero = aNumero(control.value);
  return numero === null || Number.isInteger(numero) ? null : { entero: true };
}

/**
 * Falla si el valor tiene más de 2 decimales. El backend declara `@Digits(integer = 13, fraction = 2)` en
 * `ingresosMensuales`: 13 enteros (lo cubre `INGRESOS_MAXIMOS`) y 2 decimales, y responde 400 si se pasa.
 * Comparar `n` con `n` redondeado a centavos evita los errores de coma flotante de `n * 100 % 1`.
 */
function maximoDosDecimales(control: AbstractControl<string>): ValidationErrors | null {
  const numero = aNumero(control.value);
  return numero === null || Math.round(numero * 100) / 100 === numero ? null : { decimales: true };
}

/** Texto de un campo → número; `null` si está vacío o no es un número finito. */
export function aNumero(texto: string): number | null {
  if (texto.trim() === '') {
    return null;
  }
  const numero = Number(texto);
  return Number.isFinite(numero) ? numero : null;
}

/** Número → texto para un campo (`null` deja el campo vacío). */
export function aTexto(numero: number | null): string {
  return numero === null ? '' : String(numero);
}

/**
 * Crea el formulario con las mismas reglas que valida el backend: monto de 1.000.000 a 50.000.000,
 * plazo de 6 a 60 meses e ingresos mayores que cero. Validarlas aquí evita enviar una petición que la API
 * rechazaría; el backend sigue siendo quien decide (el formulario también muestra sus errores).
 *
 * `NonNullableFormBuilder` hace que `reset()` vuelva al valor inicial (`''`) en vez de a `null`.
 * Equivalente en React: el esquema de Zod/Yup que se pasa a React Hook Form.
 */
export function crearFormularioSolicitud(fb: NonNullableFormBuilder): FormularioSolicitud {
  return fb.group({
    monto: fb.control('', [
      Validators.required,
      Validators.min(RANGO_MONTO.min),
      Validators.max(RANGO_MONTO.max),
      entero,
    ]),
    plazoMeses: fb.control('', [
      Validators.required,
      Validators.min(RANGO_PLAZO.min),
      Validators.max(RANGO_PLAZO.max),
      entero,
    ]),
    ingresosMensuales: fb.control('', [
      Validators.required,
      Validators.min(0.01),
      Validators.max(INGRESOS_MAXIMOS),
      maximoDosDecimales,
    ]),
  });
}

/** Textos de error por campo y por regla fallida. */
const MENSAJES: Record<CampoSolicitud, Record<string, string>> = {
  monto: {
    required: 'Ingrese el monto que necesita.',
    min: `El monto debe estar entre ${formatearDinero(RANGO_MONTO.min)} y ${formatearDinero(RANGO_MONTO.max)}.`,
    max: `El monto debe estar entre ${formatearDinero(RANGO_MONTO.min)} y ${formatearDinero(RANGO_MONTO.max)}.`,
    entero: 'Ingrese el monto en pesos, sin decimales.',
  },
  plazoMeses: {
    required: 'Ingrese el plazo en meses.',
    min: `El plazo debe estar entre ${RANGO_PLAZO.min} y ${RANGO_PLAZO.max} meses.`,
    max: `El plazo debe estar entre ${RANGO_PLAZO.min} y ${RANGO_PLAZO.max} meses.`,
    entero: 'Ingrese el plazo en meses completos, sin decimales.',
  },
  ingresosMensuales: {
    required: 'Ingrese sus ingresos mensuales.',
    min: 'Los ingresos mensuales deben ser mayores que cero.',
    max: `Los ingresos mensuales no pueden superar ${formatearDinero(INGRESOS_MAXIMOS)}.`,
    decimales: 'Ingrese los ingresos con máximo dos decimales.',
  },
};

/** Mensaje del primer error del control, o `null` si es válido. */
export function mensajeDeError(campo: CampoSolicitud, control: AbstractControl): string | null {
  const errores = control.errors;
  if (!errores) {
    return null;
  }
  const regla = Object.keys(errores).find((clave) => clave in MENSAJES[campo]);
  return regla ? MENSAJES[campo][regla] : 'El valor ingresado no es válido.';
}
