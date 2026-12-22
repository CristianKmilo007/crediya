import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { TarjetasApi } from './tarjetas.api';

const CONFIG = { merchantId: 'm-prueba', llavePublica: 'pk_prueba', sandbox: true };

describe('TarjetasApi', () => {
  let backend: HttpTestingController;
  let api: TarjetasApi;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    backend = TestBed.inject(HttpTestingController);
    api = TestBed.inject(TarjetasApi);
  });

  afterEach(() => backend.verify());

  it('listar pide GET /api/creditos/tarjetas', () => {
    let lista;
    api.listar().subscribe((l) => (lista = l));
    const peticion = backend.expectOne('/api/creditos/tarjetas');
    expect(peticion.request.method).toBe('GET');
    peticion.flush([{ id: 't1' }]);
    expect(lista).toEqual([{ id: 't1' }]);
  });

  it('guardar envía POST con solo el token y el identificador del dispositivo', () => {
    api.guardar({ tokenId: 'tok_falso', deviceSessionId: 'dispositivo_falso' }).subscribe();
    const peticion = backend.expectOne('/api/creditos/tarjetas');
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.body).toEqual({
      tokenId: 'tok_falso',
      deviceSessionId: 'dispositivo_falso',
    });
    peticion.flush({ id: 't1' }, { status: 201, statusText: 'Created' });
  });

  it('borrar envía DELETE al id codificado', () => {
    api.borrar('a/b').subscribe();
    const peticion = backend.expectOne('/api/creditos/tarjetas/a%2Fb');
    expect(peticion.request.method).toBe('DELETE');
    peticion.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('configuracion reutiliza la pasarela guardada: una sola petición aunque se pida dos veces', () => {
    const recibidas: unknown[] = [];
    api.configuracion().subscribe((c) => recibidas.push(c));
    api.configuracion().subscribe((c) => recibidas.push(c));
    backend
      .expectOne('/api/creditos/pagos/pasarela')
      .flush({ pasarela: 'openpay', tarjetas: CONFIG });
    expect(recibidas).toEqual([CONFIG, CONFIG]);
  });

  it('configuracion es null cuando guardar tarjetas no está disponible', () => {
    let config: unknown = 'sin respuesta';
    api.configuracion().subscribe((c) => (config = c));
    backend
      .expectOne('/api/creditos/pagos/pasarela')
      .flush({ pasarela: 'simulada', tarjetas: null });
    expect(config).toBeNull();
  });
});
