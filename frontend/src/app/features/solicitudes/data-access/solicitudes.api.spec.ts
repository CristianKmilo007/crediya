import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { solicitudDePrueba } from '@/testing/pruebas';

import { SolicitudesApi } from './solicitudes.api';

describe('SolicitudesApi', () => {
  let api: SolicitudesApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(SolicitudesApi);
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => backend.verify());

  it('crear envía POST /api/solicitudes con monto, plazoMeses e ingresosMensuales', () => {
    const creada = solicitudDePrueba();
    let recibida;
    api
      .crear({ monto: 10_000_000, plazoMeses: 24, ingresosMensuales: 3_000_000 })
      .subscribe((s) => (recibida = s));

    const peticion = backend.expectOne('/api/solicitudes');
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toEqual({
      monto: 10_000_000,
      plazoMeses: 24,
      ingresosMensuales: 3_000_000,
    });
    peticion.flush(creada, { status: 201, statusText: 'Created' });
    expect(recibida).toEqual(creada);
  });

  it('listarMias pide GET /api/solicitudes/mias sin cuerpo ni parámetros', () => {
    let lista;
    api.listarMias().subscribe((l) => (lista = l));

    const peticion = backend.expectOne('/api/solicitudes/mias');
    expect(peticion.request.method).toBe('GET');
    expect(peticion.request.params.keys()).toEqual([]);
    peticion.flush([solicitudDePrueba()]);
    expect(lista).toEqual([solicitudDePrueba()]);
  });
});
