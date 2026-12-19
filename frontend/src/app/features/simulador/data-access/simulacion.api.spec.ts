import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Simulacion } from '../models/simulacion.model';
import { SimulacionApi } from './simulacion.api';

describe('SimulacionApi', () => {
  it('consulta GET /api/simulaciones con monto y plazo como parámetros de consulta', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const api = TestBed.inject(SimulacionApi);
    const backend = TestBed.inject(HttpTestingController);
    const respuesta: Simulacion = {
      monto: 5_000_000,
      plazoMeses: 12,
      tasaEfectivaAnual: 24.5,
      tasaMensual: 1.8429,
      cuotaMensual: 475_000,
      totalAPagar: 5_700_000,
    };

    let recibida: Simulacion | undefined;
    api.simular(5_000_000, 12).subscribe((s) => (recibida = s));

    const peticion = backend.expectOne((r) => r.url === '/api/simulaciones');
    expect(peticion.request.method).toBe('GET');
    expect(peticion.request.params.get('monto')).toBe('5000000');
    expect(peticion.request.params.get('plazo')).toBe('12');
    peticion.flush(respuesta);

    expect(recibida).toEqual(respuesta);
    backend.verify();
  });
});
