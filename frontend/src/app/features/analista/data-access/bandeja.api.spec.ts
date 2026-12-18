import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { solicitudDePrueba } from '@/testing/pruebas';

import { BandejaApi } from './bandeja.api';

const ID = '7d6a1c0e-3b52-4a53-9d0f-0a2f6f6a1b11';

describe('BandejaApi', () => {
  let api: BandejaApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(BandejaApi);
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => backend.verify());

  it.each(['PENDIENTE', 'APROBADA', 'RECHAZADA'] as const)(
    'listar(%s) hace GET /api/solicitudes?estado=%s',
    (estado) => {
      let recibido: unknown;
      api.listar(estado).subscribe((r) => (recibido = r));

      const peticion = backend.expectOne((r) => r.url === '/api/solicitudes');
      expect(peticion.request.method).toBe('GET');
      expect(peticion.request.params.get('estado')).toBe(estado);
      peticion.flush([solicitudDePrueba({ estado })]);

      expect(recibido).toEqual([solicitudDePrueba({ estado })]);
    },
  );

  it('aprobar() hace POST /api/solicitudes/{id}/aprobacion sin cuerpo', () => {
    api.aprobar(ID).subscribe();

    const peticion = backend.expectOne(`/api/solicitudes/${ID}/aprobacion`);
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toBeNull();
    peticion.flush(solicitudDePrueba({ estado: 'APROBADA' }));
  });

  it('rechazar() hace POST /api/solicitudes/{id}/rechazo con { motivo }', () => {
    api.rechazar(ID, 'Ingresos no verificables').subscribe();

    const peticion = backend.expectOne(`/api/solicitudes/${ID}/rechazo`);
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toEqual({ motivo: 'Ingresos no verificables' });
    peticion.flush(solicitudDePrueba({ estado: 'RECHAZADA' }));
  });
});
