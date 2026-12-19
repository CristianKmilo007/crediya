import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { notificacionDePrueba } from '@/testing/pruebas';

import { NotificacionesApi } from './notificaciones.api';

describe('NotificacionesApi', () => {
  it('listar pide GET /api/notificaciones sin parámetros (no hay paginación)', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const backend = TestBed.inject(HttpTestingController);
    let lista;
    TestBed.inject(NotificacionesApi)
      .listar()
      .subscribe((l) => (lista = l));

    const peticion = backend.expectOne('/api/notificaciones');
    expect(peticion.request.method).toBe('GET');
    expect(peticion.request.params.keys()).toEqual([]);
    peticion.flush([notificacionDePrueba()]);

    expect(lista).toEqual([notificacionDePrueba()]);
    backend.verify();
  });
});
