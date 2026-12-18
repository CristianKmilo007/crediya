import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';

import { ApiError } from './api-error';
import { CargaRemota, crearCargaRemota } from './carga-remota';

/** Componente mínimo: `crearCargaRemota` necesita un contexto de inyección y un `DestroyRef`. */
@Component({ selector: 'app-prueba', template: '' })
class PruebaComponent {
  fuente: () => Observable<string[]> = () => new Subject<string[]>();
  carga!: CargaRemota<string[]>;
  constructor() {
    this.carga = crearCargaRemota(() => this.fuente());
  }
}

describe('crearCargaRemota', () => {
  function crear(fuente: () => Observable<string[]>): CargaRemota<string[]> {
    const fixture = TestBed.createComponent(PruebaComponent);
    fixture.componentInstance.fuente = fuente;
    return fixture.componentInstance.carga;
  }

  it('no pide nada hasta que se llama a cargar() y luego expone los datos', () => {
    const respuesta = new Subject<string[]>();
    const peticiones = vi.fn(() => respuesta);
    const carga = crear(peticiones);
    expect(peticiones).not.toHaveBeenCalled();
    expect(carga.datos()).toBeNull();

    carga.cargar();
    expect(carga.cargando()).toBe(true);

    respuesta.next(['a']);
    expect(carga.datos()).toEqual(['a']);
    expect(carga.cargando()).toBe(false);
    expect(carga.error()).toBeNull();
  });

  it('un error queda en la signal y conserva los datos anteriores en una recarga', () => {
    let intento = 0;
    const carga = crear(() =>
      ++intento === 1
        ? new Observable<string[]>((s) => {
            s.next(['a']);
            s.complete();
          })
        : throwError(() => new ApiError(0, 'SIN_CONEXION', 'Sin conexión')),
    );
    carga.cargar();
    carga.cargar();

    expect(carga.error()?.codigo).toBe('SIN_CONEXION');
    expect(carga.datos()).toEqual(['a']);
    expect(carga.cargando()).toBe(false);
  });

  it('un error que no es ApiError se muestra con el mensaje genérico', () => {
    const carga = crear(() => throwError(() => new Error('boom')));
    carga.cargar();
    expect(carga.error()?.mensaje).toBe('Ocurrió un error inesperado. Intente de nuevo más tarde.');
  });

  it('una excepción síncrona de la fuente pasa al estado de error y un cargar() posterior sigue funcionando', () => {
    let intento = 0;
    const carga = crear(() => {
      if (++intento === 1) {
        throw new Error('falla antes de devolver el Observable');
      }
      return of(['b']);
    });

    carga.cargar();
    expect(carga.error()?.mensaje).toBe('Ocurrió un error inesperado. Intente de nuevo más tarde.');
    expect(carga.cargando()).toBe(false);

    carga.cargar();
    expect(carga.datos()).toEqual(['b']);
    expect(carga.error()).toBeNull();
    expect(carga.cargando()).toBe(false);
  });

  it('una recarga cancela la petición anterior', () => {
    const cancelada = vi.fn();
    const primera = new Observable<string[]>(() => cancelada);
    let n = 0;
    const carga = crear(() => (n++ === 0 ? primera : new Subject<string[]>()));
    carga.cargar();
    carga.cargar();
    expect(cancelada).toHaveBeenCalledTimes(1);
  });
});
