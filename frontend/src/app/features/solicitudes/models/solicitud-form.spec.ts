import { TestBed } from '@angular/core/testing';
import { NonNullableFormBuilder } from '@angular/forms';

import { crearFormularioSolicitud, mensajeDeError } from './solicitud-form';

describe('formulario de solicitud', () => {
  function crear() {
    return crearFormularioSolicitud(TestBed.inject(NonNullableFormBuilder));
  }

  it('empieza vacío e inválido y valida los textos con puntos de miles como números', () => {
    const form = crear();
    expect(form.invalid).toBe(true);
    form.setValue({ monto: '10.000.000', plazoMeses: '24', ingresosMensuales: '3.000.000' });
    expect(form.valid).toBe(true);
  });

  it.each([
    ['monto', '1.000.000', '999.999'],
    ['monto', '50.000.000', '50.000.001'],
    ['plazoMeses', '6', '5'],
    ['plazoMeses', '60', '61'],
    ['ingresosMensuales', '1', '0'],
    ['ingresosMensuales', '9.999.999.999.999', '10.000.000.000.000'],
  ] as const)('%s admite %s y rechaza %s', (campo, dentro, fuera) => {
    const control = crear().controls[campo];
    control.setValue(dentro);
    expect(mensajeDeError(campo, control)).toBeNull();
    control.setValue(fuera);
    expect(mensajeDeError(campo, control)).toMatch(/entre|mayores que cero|no pueden superar/);
  });

  it('un campo vacío pide el dato', () => {
    const { monto } = crear().controls;
    expect(mensajeDeError('monto', monto)).toBe('Ingrese el monto que necesita.');
  });
});
