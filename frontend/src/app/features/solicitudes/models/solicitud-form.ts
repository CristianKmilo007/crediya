import {
  AbstractControl,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';

import { RANGO_MONTO, RANGO_PLAZO } from '@/features/simulador/models/simulacion.model';
import { formatearDinero } from '@/shared/ui/dinero.pipe';
import { aNumero } from '@/shared/ui/numero-con-miles.directive';

import { CampoSolicitud, INGRESOS_MAXIMOS } from './solicitud.model';

/**
 * Formulario tipado de la solicitud. Cada control guarda el TEXTO del campo ("2.500.000", o `''` si está
 * vacío), no un número: el `input` de Zard UI entrega siempre `target.value`, que es un `string`. Tipar los
 * controles como `number` sería mentir; los números salen de `aNumero()`.
 */
export type FormularioSolicitud = FormGroup<Record<CampoSolicitud, FormControl<string>>>;

/**
 * Falla con `min` o `max` si el número del campo se sale del rango. Reemplaza a `Validators.min` y
 * `Validators.max`, que no entienden los puntos de miles: "2.500.000" les parece 2,5.
 */
function entre(minimo: number, maximo: number): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const numero = aNumero(control.value);
    if (numero === null) {
      return null;
    }
    if (numero < minimo) {
      return { min: true };
    }
    return numero > maximo ? { max: true } : null;
  };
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
    monto: fb.control('', [Validators.required, entre(RANGO_MONTO.min, RANGO_MONTO.max)]),
    plazoMeses: fb.control('', [Validators.required, entre(RANGO_PLAZO.min, RANGO_PLAZO.max)]),
    ingresosMensuales: fb.control('', [Validators.required, entre(1, INGRESOS_MAXIMOS)]),
  });
}

/** Textos de error por campo y por regla fallida. */
const MENSAJES: Record<CampoSolicitud, Record<string, string>> = {
  monto: {
    required: 'Ingrese el monto que necesita.',
    min: `El monto debe estar entre ${formatearDinero(RANGO_MONTO.min)} y ${formatearDinero(RANGO_MONTO.max)}.`,
    max: `El monto debe estar entre ${formatearDinero(RANGO_MONTO.min)} y ${formatearDinero(RANGO_MONTO.max)}.`,
  },
  plazoMeses: {
    required: 'Ingrese el plazo en meses.',
    min: `El plazo debe estar entre ${RANGO_PLAZO.min} y ${RANGO_PLAZO.max} meses.`,
    max: `El plazo debe estar entre ${RANGO_PLAZO.min} y ${RANGO_PLAZO.max} meses.`,
  },
  ingresosMensuales: {
    required: 'Ingrese sus ingresos mensuales.',
    min: 'Los ingresos mensuales deben ser mayores que cero.',
    max: `Los ingresos mensuales no pueden superar ${formatearDinero(INGRESOS_MAXIMOS)}.`,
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
