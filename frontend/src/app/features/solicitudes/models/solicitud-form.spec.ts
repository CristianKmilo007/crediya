import { TestBed } from '@angular/core/testing';
import { NonNullableFormBuilder } from '@angular/forms';

import { aNumero, aTexto, crearFormularioSolicitud, mensajeDeError } from './solicitud-form';

describe('formulario de solicitud', () => {
  it('convierte entre el texto del campo y el número', () => {
    expect(aNumero('5000000')).toBe(5_000_000);
    expect(aNumero(' 12 ')).toBe(12);
    expect(aNumero('')).toBeNull();
    expect(aNumero('   ')).toBeNull();
    expect(aNumero('abc')).toBeNull();
    expect(aTexto(24)).toBe('24');
    expect(aTexto(null)).toBe('');
  });

  it('empieza vacío e inválido y valida los textos como números', () => {
    const form = TestBed.runInInjectionContext(() =>
      crearFormularioSolicitud(TestBed.inject(NonNullableFormBuilder)),
    );
    expect(form.invalid).toBe(true);
    form.setValue({ monto: '10000000', plazoMeses: '24', ingresosMensuales: '3000000.50' });
    expect(form.valid).toBe(true);

    form.controls.monto.setValue('1500000.5');
    expect(mensajeDeError('monto', form.controls.monto)).toBe(
      'Ingrese el monto en pesos, sin decimales.',
    );
    form.controls.plazoMeses.setValue('61');
    expect(mensajeDeError('plazoMeses', form.controls.plazoMeses)).toContain('entre 6 y 60 meses');
    form.controls.ingresosMensuales.setValue('0');
    expect(mensajeDeError('ingresosMensuales', form.controls.ingresosMensuales)).toContain(
      'mayores que cero',
    );
  });

  it('los ingresos admiten hasta 2 decimales, como el @Digits del backend', () => {
    const form = TestBed.runInInjectionContext(() =>
      crearFormularioSolicitud(TestBed.inject(NonNullableFormBuilder)),
    );
    const ingresos = form.controls.ingresosMensuales;

    for (const valido of ['3000000', '3000000.5', '3000000.50', '0.07', '1234567.89']) {
      ingresos.setValue(valido);
      expect(mensajeDeError('ingresosMensuales', ingresos), valido).toBeNull();
    }
    for (const invalido of ['3000000.505', '0.015', '1234567.891']) {
      ingresos.setValue(invalido);
      expect(mensajeDeError('ingresosMensuales', ingresos), invalido).toBe(
        'Ingrese los ingresos con máximo dos decimales.',
      );
    }
  });

  it('un campo válido no tiene mensaje de error', () => {
    const form = TestBed.runInInjectionContext(() =>
      crearFormularioSolicitud(TestBed.inject(NonNullableFormBuilder)),
    );
    form.controls.monto.setValue('2000000');
    expect(mensajeDeError('monto', form.controls.monto)).toBeNull();
  });
});
