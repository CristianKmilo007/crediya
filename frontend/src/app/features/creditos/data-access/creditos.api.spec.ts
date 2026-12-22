import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { creditoDePrueba, creditoDetalleDePrueba, movimientoDePrueba } from '@/testing/pruebas';

import { CreditosApi } from './creditos.api';

const ID = '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01';

describe('CreditosApi', () => {
  let api: CreditosApi;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(CreditosApi);
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => backend.verify());

  it('listar pide GET /api/creditos sin cuerpo ni parámetros', () => {
    let lista;
    api.listar().subscribe((l) => (lista = l));

    const peticion = backend.expectOne('/api/creditos');
    expect(peticion.request.method).toBe('GET');
    expect(peticion.request.params.keys()).toEqual([]);
    peticion.flush([creditoDePrueba()]);
    expect(lista).toEqual([creditoDePrueba()]);
  });

  it('obtener pide GET /api/creditos/{id}', () => {
    let detalle;
    api.obtener(ID).subscribe((d) => (detalle = d));

    const peticion = backend.expectOne(`/api/creditos/${ID}`);
    expect(peticion.request.method).toBe('GET');
    peticion.flush(creditoDetalleDePrueba());
    expect(detalle).toEqual(creditoDetalleDePrueba());
  });

  it('movimientos pide la primera página con limite=20 y sin antesDe', () => {
    api.movimientos(ID).subscribe();

    const peticion = backend.expectOne((r) => r.url === `/api/creditos/${ID}/movimientos`);
    expect(peticion.request.method).toBe('GET');
    expect(peticion.request.params.get('limite')).toBe('20');
    expect(peticion.request.params.has('antesDe')).toBe(false);
    peticion.flush({ items: [movimientoDePrueba()], siguienteCursor: null });
  });

  it('movimientos envía el cursor recibido como antesDe', () => {
    api.movimientos(ID, '2027-01-18T15:00:00.123456Z').subscribe();

    const peticion = backend.expectOne((r) => r.url === `/api/creditos/${ID}/movimientos`);
    expect(peticion.request.params.get('antesDe')).toBe('2027-01-18T15:00:00.123456Z');
    expect(peticion.request.params.get('limite')).toBe('20');
    peticion.flush({ items: [], siguienteCursor: null });
  });

  it('pagar envía POST con la cabecera Idempotency-Key y sin cuerpo', () => {
    let pago;
    api.pagar(ID, 4, 'llave-1').subscribe((p) => (pago = p));

    const peticion = backend.expectOne(`/api/creditos/${ID}/cuotas/4/pago`);
    expect(peticion.request.method).toBe('POST');
    expect(peticion.request.headers.get('Idempotency-Key')).toBe('llave-1');
    expect(peticion.request.body).toBeNull();
    const respuesta = {
      creditoId: ID,
      numeroCuota: 4,
      valor: 519_348.94,
      saldoPendiente: 8_000_000,
      estadoCredito: 'VIGENTE',
      pagadoEn: '2027-04-18T15:00:00.123456Z',
    };
    peticion.flush(respuesta);
    expect(pago).toEqual(respuesta);
  });

  describe('pago en línea (Openpay)', () => {
    const INTENTO = '9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f';
    const pagoEnLinea = {
      intentoId: INTENTO,
      creditoId: ID,
      numeroCuota: 1,
      valor: 936_496.68,
      estado: 'PENDIENTE',
      urlPago: 'https://sandbox-dashboard.openpay.co/paynet-pdf/abc',
      motivo: null,
    };

    it('pasarela pide GET /api/creditos/pagos/pasarela', () => {
      let activa;
      api.pasarela().subscribe((p) => (activa = p));

      const peticion = backend.expectOne('/api/creditos/pagos/pasarela');
      expect(peticion.request.method).toBe('GET');
      peticion.flush({ pasarela: 'openpay' });
      expect(activa).toEqual({ pasarela: 'openpay' });
    });

    it('pasarela guarda la respuesta: la segunda llamada no vuelve a pedirla', () => {
      const recibidas: unknown[] = [];
      api.pasarela().subscribe((p) => recibidas.push(p));
      backend.expectOne('/api/creditos/pagos/pasarela').flush({ pasarela: 'simulada' });

      api.pasarela().subscribe((p) => recibidas.push(p));
      backend.expectNone('/api/creditos/pagos/pasarela');
      expect(recibidas).toEqual([{ pasarela: 'simulada' }, { pasarela: 'simulada' }]);
    });

    it('pasarela propaga el error y no lo guarda: la siguiente llamada vuelve a preguntar', () => {
      let fallo: unknown;
      api.pasarela().subscribe({ error: (e: unknown) => (fallo = e) });
      backend
        .expectOne('/api/creditos/pagos/pasarela')
        .flush('x', { status: 500, statusText: 'Error' });
      expect(fallo).toBeDefined();

      let activa;
      api.pasarela().subscribe((p) => (activa = p));
      backend.expectOne('/api/creditos/pagos/pasarela').flush({ pasarela: 'openpay' });
      expect(activa).toEqual({ pasarela: 'openpay' });
    });

    it('iniciarPagoEnLinea envía POST sin cuerpo a .../cuotas/{numero}/pago-en-linea', () => {
      let pago;
      api.iniciarPagoEnLinea(ID, 1).subscribe((p) => (pago = p));

      const peticion = backend.expectOne(`/api/creditos/${ID}/cuotas/1/pago-en-linea`);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toBeNull();
      peticion.flush(pagoEnLinea);
      expect(pago).toEqual(pagoEnLinea);
    });

    it('pagarConTarjeta envía POST con solo el id de la tarjeta y el del dispositivo', () => {
      let pago;
      api
        .pagarConTarjeta(ID, 2, { tarjetaId: 't1', deviceSessionId: 'dispositivo-falso' })
        .subscribe((p) => (pago = p));

      const peticion = backend.expectOne(`/api/creditos/${ID}/cuotas/2/pago-con-tarjeta`);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toEqual({ tarjetaId: 't1', deviceSessionId: 'dispositivo-falso' });
      peticion.flush({ ...pagoEnLinea, estado: 'APROBADO', urlPago: null });
      expect(pago).toMatchObject({ estado: 'APROBADO', urlPago: null });
    });

    it('confirmarPagoEnLinea envía POST sin cuerpo a .../pagos/intentos/{id}/confirmacion', () => {
      let pago;
      api.confirmarPagoEnLinea(INTENTO).subscribe((p) => (pago = p));

      const peticion = backend.expectOne(`/api/creditos/pagos/intentos/${INTENTO}/confirmacion`);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toBeNull();
      peticion.flush({ ...pagoEnLinea, estado: 'APROBADO', urlPago: null });
      expect(pago).toMatchObject({ estado: 'APROBADO', urlPago: null });
    });
  });
});
