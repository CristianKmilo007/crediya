import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { NAVEGADOR } from '@/core/navegador';
import { RELOJ } from '@/core/reloj';
import { errorInterceptor } from '@/core/http/error.interceptor';
import { ZardSonnerService } from '@/shared/components/sonner';
import { creditoDetalleDePrueba, cuotasDePrueba, movimientoDePrueba } from '@/testing/pruebas';

import { CreditoDetalle, PaginaMovimientos } from '../models/credito.model';
import { CreditoDetallePage } from './credito-detalle-page';

const ID = '5b0f3a52-4c0b-4c2f-8d57-2b1d7c1f0a01';
const URL_PASARELA = '/api/creditos/pagos/pasarela';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

describe('CreditoDetallePage', () => {
  const sonner = { success: vi.fn(), info: vi.fn(), error: vi.fn() };
  /** Navegador falso: comprueba a dónde se enviaría al cliente sin abandonar la página de la prueba. */
  const navegador = { irA: vi.fn() };
  /** "Ahora" fijo: 20 de febrero de 2027, mediodía en Bogotá. La cuota 1 (18 ene) y la 2 (18 feb) ya pasaron. */
  let ahora = Date.parse('2027-02-20T12:00:00-05:00');
  let fixture: ComponentFixture<CreditoDetallePage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  /** Texto de un elemento con los espacios (incluidos los no separables de ICU) reducidos a uno. */
  const plano = (el: Element | null) => (el?.textContent ?? '').replace(/\s+/g, ' ');
  const texto = () => plano(raiz());
  const pedirDetalle = () => backend.expectOne(`/api/creditos/${ID}`);
  const esMovimientos = (r: { url: string }) => r.url === `/api/creditos/${ID}/movimientos`;
  const esPago = (r: { method: string; url: string }) =>
    r.method === 'POST' && r.url.endsWith('/pago');

  beforeEach(() => {
    ahora = Date.parse('2027-02-20T12:00:00-05:00');
    Object.values(sonner).forEach((f) => f.mockClear());
    navegador.irA.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
        { provide: NAVEGADOR, useValue: navegador },
        { provide: RELOJ, useValue: () => ahora },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    // La página pregunta la pasarela al abrirse: la consulta que ninguna prueba respondió se contesta aquí para
    // que `verify()` solo vea las peticiones inesperadas.
    backend.match(URL_PASARELA).forEach((p) => p.flush({ pasarela: 'simulada' }));
    backend.verify();
  });

  /** Crea la página con el `id` de la ruta; deja la petición del crédito pendiente. */
  function abrir(): void {
    fixture = TestBed.createComponent(CreditoDetallePage);
    fixture.componentRef.setInput('id', ID);
    fixture.detectChanges();
  }

  /** Abre la página y responde el crédito. */
  function abrirCon(detalle: CreditoDetalle): void {
    abrir();
    pedirDetalle().flush(detalle);
    fixture.detectChanges();
  }

  const error = (codigo: string, mensaje: string, status: number) => ({
    cuerpo: { codigo, mensaje },
    opciones: { status, statusText: 'x' },
  });

  describe('resumen y talonario', () => {
    it('muestra esqueletos en una región status mientras carga', () => {
      abrir();
      expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
      expect(raiz().querySelector('[role=status]')?.textContent).toContain('Cargando el crédito');
      pedirDetalle().flush(creditoDetalleDePrueba());
    });

    it('resume monto, saldo, cuota, tasa E.A., plazo, desembolso y estado', () => {
      abrirCon(creditoDetalleDePrueba({ saldoPendiente: 8_500_000 }));

      const resumen = plano(raiz().querySelector('app-credito-resumen'));
      expect(resumen).toContain('$10.000.000,00');
      expect(resumen).toContain('$8.500.000,00');
      expect(resumen).toContain('$519.348,94');
      expect(resumen).toContain('24,50 %');
      expect(resumen).toContain('6 meses');
      expect(resumen).toContain('18 dic 2026');
      expect(resumen).toContain('Vigente');
    });

    it('la próxima cuota es un cupón completo con capital, interés y el botón "Pagar cuota"', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));

      const cupon = raiz().querySelector('[data-testid=cupon-proxima]')!;
      const contenido = plano(cupon);
      expect(contenido).toContain('Próxima cuota: 3 de 6');
      expect(contenido).toContain('$519.348,94');
      expect(contenido).toContain('Vence el 18 de marzo de 2027');
      expect(contenido).toContain('Capital');
      expect(contenido).toContain('$394.348,94');
      expect(contenido).toContain('Interés');
      expect(contenido).toContain('$125.000,00');
      expect(cupon.querySelector('button')?.textContent).toContain('Pagar cuota');
      // La próxima cuota no se repite entre los cupones compactos.
      expect(raiz().querySelectorAll('app-cupon-cuota')).toHaveLength(5);
      expect(raiz().querySelectorAll('[data-testid=cupon-proxima] button')).toHaveLength(1);
    });

    it('al abrir la página pregunta la pasarela y el talonario muestra la pista de Openpay', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      // Mientras la pasarela no se conoce no hay pista.
      expect(raiz().querySelector('[data-testid=ayuda-pago]')).toBeNull();

      backend.expectOne(URL_PASARELA).flush({ pasarela: 'openpay' });
      fixture.detectChanges();

      const ayuda = plano(raiz().querySelector('[data-testid=ayuda-pago]'));
      expect(ayuda).toContain('Tarjeta, PSE o efectivo');
      expect(ayuda).toContain('Openpay');
      expect(ayuda).toContain('modo de prueba');
      expect(ayuda).not.toContain('simulado');
    });

    it('con la pasarela simulada el talonario conserva la pista del pago simulado', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      backend.expectOne(URL_PASARELA).flush({ pasarela: 'simulada' });
      fixture.detectChanges();

      expect(plano(raiz().querySelector('[data-testid=ayuda-pago]'))).toContain(
        'El pago es simulado: no se piden datos de tarjeta ni de cuenta.',
      );
    });

    it('si la consulta temprana de la pasarela falla no se ve ningún error ni pista', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      const { cuerpo, opciones } = error('ERROR_INTERNO', 'Falló la consulta.', 500);
      backend.expectOne(URL_PASARELA).flush(cuerpo, opciones);
      fixture.detectChanges();

      expect(raiz().querySelector('[data-testid=ayuda-pago]')).toBeNull();
      expect(raiz().querySelector('z-alert[role=alert]')).toBeNull();
      expect(raiz().querySelector('[data-testid=cupon-proxima] button')).not.toBeNull();
    });

    it('las cuotas pagadas llevan el sello "Pagada" y la fecha del pago, y las demás no', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));

      const sellos = raiz().querySelectorAll('.sello-pagada');
      expect(sellos).toHaveLength(2);
      expect(sellos[0].textContent?.trim()).toBe('Pagada');
      expect(sellos[0].getAttribute('data-sello')).toBe('pagada');
      // Al abrir el crédito ningún sello es nuevo: no se anima nada que ya estaba pagado.
      expect(raiz().querySelectorAll('[data-sello-nuevo]')).toHaveLength(0);

      const compactas = [...raiz().querySelectorAll('app-cupon-cuota')].map((c) => plano(c));
      expect(compactas[0]).toContain('18 ene 2027'); // pagada el 18 de enero (10 a. m. en Bogotá)
      expect(compactas[0]).toContain('$519.348,94');
      expect(compactas[2]).not.toContain('Pagada');
      expect(compactas[2]).toContain('Vence el 18 abr 2027');
    });

    it('con "hoy" fijo marca como vencidas las pendientes cuyo día ya pasó, incluida la próxima', () => {
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 0) }));

      // Hoy es 2027-02-20: la 1 (18 ene, la próxima, en cupón completo) y la 2 (18 feb) están vencidas.
      const vencidas = raiz().querySelectorAll('[data-testid=vencida]');
      expect(vencidas).toHaveLength(2);
      expect(
        raiz().querySelector('[data-testid=cupon-proxima] [data-testid=vencida]'),
      ).not.toBeNull();
      const compactas = [...raiz().querySelectorAll('app-cupon-cuota')];
      expect(compactas[0].querySelector('[data-testid=vencida]')?.textContent).toBe('Vencida');
      expect(compactas[0].querySelector('[data-testid=vencida]')?.className).toContain(
        'text-cereza',
      );
      expect(compactas[1].querySelector('[data-testid=vencida]')).toBeNull(); // la 3 vence el 18 de marzo
    });

    it('una cuota que vence hoy todavía no está vencida: el día cambia a medianoche de Bogotá', () => {
      ahora = Date.parse('2027-02-18T23:59:00-05:00'); // 04:59 UTC del 19: en Bogotá sigue siendo el 18
      abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) }));
      // La próxima es la 2 (vence el 18 de febrero) y no está vencida.
      expect(raiz().querySelectorAll('[data-testid=vencida]')).toHaveLength(0);
    });

    it('con 60 cuotas dibuja un cupón compacto por cuota restante, sin desplazamiento propio', () => {
      abrirCon(creditoDetalleDePrueba({ plazoMeses: 60, cuotas: cuotasDePrueba(60, 10) }));

      expect(raiz().querySelectorAll('app-cupon-cuota')).toHaveLength(59);
      expect(raiz().querySelectorAll('.sello-pagada')).toHaveLength(10);
      expect(raiz().querySelector('ul[aria-label="Cuotas del crédito"]')?.className).toContain(
        'grid',
      );
    });

    it('un crédito pagado no ofrece pagar y muestra "Crédito pagado"', () => {
      abrirCon(
        creditoDetalleDePrueba({
          estado: 'PAGADO',
          saldoPendiente: 0,
          cuotas: cuotasDePrueba(6, 6),
        }),
      );

      expect(texto()).toContain('Crédito pagado');
      expect(raiz().querySelector('[data-testid=cupon-proxima]')).toBeNull();
      expect(raiz().querySelectorAll('.sello-pagada')).toHaveLength(6);
      expect(
        [...raiz().querySelectorAll('button')].some((b) => b.textContent?.includes('Pagar cuota')),
      ).toBe(false);
    });
  });

  describe('errores al cargar', () => {
    it('un 404 CREDITO_NO_ENCONTRADO muestra "no encontrado" con un enlace a Mis créditos', () => {
      abrir();
      const { cuerpo, opciones } = error('CREDITO_NO_ENCONTRADO', 'No existe el crédito.', 404);
      pedirDetalle().flush(cuerpo, opciones);
      fixture.detectChanges();

      const vacio = raiz().querySelector('z-empty')!;
      expect(vacio.textContent).toContain('No encontramos este crédito');
      const enlace = vacio.querySelector('a')!;
      expect(enlace.textContent).toContain('Volver a Mis créditos');
      expect(enlace.getAttribute('href')).toBe('/creditos');
      expect(raiz().querySelector('z-alert')).toBeNull();
      expect(raiz().querySelector('z-tab-group')).toBeNull();
    });

    it('un error de conexión muestra la alerta y "Reintentar" vuelve a pedir el crédito', () => {
      abrir();
      pedirDetalle().error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();

      expect(raiz().querySelector('z-alert')?.textContent).toContain(
        'No fue posible conectar con el servidor. Intente de nuevo.',
      );
      const reintentar = [...raiz().querySelectorAll('button')].find((b) =>
        b.textContent?.includes('Reintentar'),
      )!;
      reintentar.click();
      fixture.detectChanges();
      pedirDetalle().flush(creditoDetalleDePrueba());
      fixture.detectChanges();

      expect(raiz().querySelector('z-alert')).toBeNull();
      expect(raiz().querySelector('app-credito-resumen')).not.toBeNull();
    });
  });

  describe('movimientos', () => {
    const pagina = (n: number, cursor: string | null): PaginaMovimientos => ({
      items: Array.from({ length: n }, (_, i) =>
        movimientoDePrueba({ id: `m-${cursor ?? 'fin'}-${i}`, numeroCuota: i + 1 }),
      ),
      siguienteCursor: cursor,
    });

    const abrirPestanaMovimientos = () => {
      const pestana = [...raiz().querySelectorAll<HTMLButtonElement>('[role=tab]')].find((b) =>
        b.textContent?.includes('Movimientos'),
      )!;
      pestana.click();
      fixture.detectChanges();
    };
    const botonCargarMas = () =>
      [...raiz().querySelectorAll('button')].find((b) => b.textContent?.includes('Cargar más'));
    const filas = () => raiz().querySelectorAll('app-movimientos-lista ul > li');

    beforeEach(() => abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) })));

    it('no pide nada hasta abrir la pestaña y la primera vez pide 20 sin cursor', () => {
      backend.expectNone(esMovimientos);

      abrirPestanaMovimientos();
      const peticion = backend.expectOne(esMovimientos);
      expect(peticion.request.params.get('limite')).toBe('20');
      expect(peticion.request.params.has('antesDe')).toBe(false);
      peticion.flush(pagina(1, null));

      // Volver a abrir la pestaña no repite la petición.
      abrirPestanaMovimientos();
      backend.expectNone(esMovimientos);
    });

    it('muestra tipo, icono, valor, saldo después, número de cuota y fecha, del más reciente al más antiguo', () => {
      abrirPestanaMovimientos();
      backend.expectOne(esMovimientos).flush({
        items: [
          movimientoDePrueba({ id: 'a', numeroCuota: 1, saldoDespues: 9_480_651.06 }),
          movimientoDePrueba({
            id: 'b',
            tipo: 'DESEMBOLSO',
            numeroCuota: null,
            valor: 10_000_000,
            saldoDespues: 10_000_000,
            ocurridoEn: '2026-12-18T14:30:00.123456Z',
          }),
        ],
        siguienteCursor: null,
      });
      fixture.detectChanges();

      const [pago, desembolso] = [...filas()].map((f) => plano(f));
      expect(pago).toContain('Pago de cuota');
      expect(pago).toContain('cuota 1');
      expect(pago).toContain('$519.348,94');
      expect(pago).toContain('Saldo después: $9.480.651,06');
      expect(pago).toContain('18 de enero de 2027, 10:00 a. m.');
      const icono = (i: number) => filas()[i].querySelector('ng-icon svg')?.outerHTML;
      expect(icono(0)).toBeDefined();
      expect(desembolso).toContain('Desembolso');
      expect(desembolso).not.toContain('cuota');
      expect(desembolso).toContain('18 de diciembre de 2026, 9:30 a. m.');
      expect(icono(1)).toBeDefined();
      expect(icono(0)).not.toBe(icono(1)); // un icono distinto por tipo
      expect(botonCargarMas()).toBeUndefined(); // el cursor es null: no hay más páginas
    });

    it('"Cargar más" envía el cursor como antesDe, agrega la página y desaparece al terminar', () => {
      abrirPestanaMovimientos();
      backend.expectOne(esMovimientos).flush(pagina(2, '2027-01-10T10:00:00.123456Z'));
      fixture.detectChanges();
      expect(filas()).toHaveLength(2);

      botonCargarMas()!.click();
      fixture.detectChanges();
      const segunda = backend.expectOne(esMovimientos);
      expect(segunda.request.params.get('antesDe')).toBe('2027-01-10T10:00:00.123456Z');
      expect(segunda.request.params.get('limite')).toBe('20');
      segunda.flush(pagina(3, '2027-01-01T10:00:00.123456Z'));
      fixture.detectChanges();
      expect(filas()).toHaveLength(5);

      botonCargarMas()!.click();
      fixture.detectChanges();
      const tercera = backend.expectOne(esMovimientos);
      expect(tercera.request.params.get('antesDe')).toBe('2027-01-01T10:00:00.123456Z');
      tercera.flush(pagina(1, null));
      fixture.detectChanges();

      expect(filas()).toHaveLength(6);
      expect(botonCargarMas()).toBeUndefined();
    });

    it('si "Cargar más" falla conserva lo cargado y "Reintentar" repite la misma página', () => {
      abrirPestanaMovimientos();
      backend.expectOne(esMovimientos).flush(pagina(2, 'cursor-1'));
      fixture.detectChanges();

      botonCargarMas()!.click();
      fixture.detectChanges();
      backend.expectOne(esMovimientos).error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();

      expect(filas()).toHaveLength(2);
      const alerta = raiz().querySelector('app-movimientos-lista z-alert')!;
      expect(alerta.textContent).toContain('No fue posible cargar los movimientos');
      expect(botonCargarMas()).toBeDefined();

      const reintentar = [
        ...raiz().querySelectorAll<HTMLButtonElement>('app-movimientos-lista button'),
      ].find((b) => b.textContent?.includes('Reintentar'))!;
      reintentar.click();
      fixture.detectChanges();
      const nueva = backend.expectOne(esMovimientos);
      expect(nueva.request.params.get('antesDe')).toBe('cursor-1');
      nueva.flush(pagina(1, null));
      fixture.detectChanges();

      expect(filas()).toHaveLength(3);
      expect(raiz().querySelector('app-movimientos-lista z-alert')).toBeNull();
    });

    it('si la primera página falla muestra la alerta con "Reintentar"', () => {
      abrirPestanaMovimientos();
      backend.expectOne(esMovimientos).error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();

      expect(raiz().querySelector('app-movimientos-lista z-alert')).not.toBeNull();
      expect(filas()).toHaveLength(0);
    });

    it('sin movimientos muestra el estado vacío', () => {
      abrirPestanaMovimientos();
      backend.expectOne(esMovimientos).flush({ items: [], siguienteCursor: null });
      fixture.detectChanges();

      expect(raiz().querySelector('app-movimientos-lista z-empty')?.textContent).toContain(
        'Aún no hay movimientos',
      );
    });
  });

  describe('pago', () => {
    const overlay = () => document.querySelector('.cdk-overlay-container') as HTMLElement;
    const panel = () => overlay().querySelector<HTMLElement>('[role=alertdialog]');
    const dialogoAbierto = () => panel()?.getAttribute('data-state') === 'open';
    const botonDelDialogo = (nombre: string) =>
      [...panel()!.querySelectorAll('button')].find((b) => b.textContent?.includes(nombre))!;

    async function asentar(): Promise<void> {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    }

    /**
     * Pulsa "Pagar cuota" en el cupón, responde la pasarela activa y espera a que el diálogo abra. La pasarela se
     * pregunta una sola vez por sesión (la API la guarda), así que en la segunda apertura no hay petición.
     */
    async function abrirDialogo(pasarela: 'simulada' | 'openpay' = 'simulada'): Promise<void> {
      raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
      backend.match(URL_PASARELA).forEach((p) => p.flush({ pasarela }));
      await asentar();
    }

    /** Confirma en el diálogo y devuelve la petición de pago. */
    async function confirmar(): Promise<TestRequest> {
      botonDelDialogo('Pagar cuota').click();
      await asentar();
      return backend.expectOne(esPago);
    }

    const respuestaPago = {
      creditoId: ID,
      numeroCuota: 2,
      valor: 519_348.94,
      saldoPendiente: 7_000_000,
      estadoCredito: 'VIGENTE',
      pagadoEn: '2027-02-20T17:00:00.123456Z',
    };

    beforeEach(() => abrirCon(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) })));

    it('pedir pagar abre una confirmación con la cuota y el monto, sin pedir datos de pago', async () => {
      await abrirDialogo();

      expect(dialogoAbierto()).toBe(true);
      const dialogo = plano(panel());
      expect(dialogo).toContain('Pagar la cuota 2');
      expect(plano(panel()!.querySelector('[data-testid=valor-a-cobrar]')).trim()).toBe('$519.348,94');
      expect(dialogo).toContain('Pago simulado: no se piden datos de tarjeta ni de cuenta bancaria.');
      expect(panel()!.querySelector('[data-testid=aviso-redondeo]')).toBeNull();
      expect(dialogo).toContain('Cancelar');
      expect(panel()!.querySelectorAll('input, select, textarea')).toHaveLength(0);
      backend.expectNone(esPago);
    });

    it('"Cancelar" cierra sin enviar nada', async () => {
      await abrirDialogo();
      botonDelDialogo('Cancelar').click();
      await asentar();

      expect(dialogoAbierto()).toBe(false);
      backend.expectNone(esPago);
    });

    it('confirmar envía POST con una Idempotency-Key UUID, avisa, recarga el crédito y cierra', async () => {
      const peticion = await confirmar_();
      expect(peticion.request.url).toBe(`/api/creditos/${ID}/cuotas/2/pago`);
      expect(peticion.request.headers.get('Idempotency-Key')).toMatch(UUID);
      peticion.flush(respuestaPago);
      await asentar();

      expect(sonner.success).toHaveBeenCalledWith('Pago registrado: la cuota 2 quedó pagada.');
      expect(dialogoAbierto()).toBe(false);
      // El crédito se vuelve a pedir y ahora la cuota 2 está pagada.
      pedirDetalle().flush(
        creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2), saldoPendiente: 7_000_000 }),
      );
      fixture.detectChanges();
      expect(raiz().querySelectorAll('.sello-pagada')).toHaveLength(2);
      expect(raiz().querySelector('[data-testid=cupon-proxima]')?.textContent).toContain(
        'Próxima cuota: 3 de 6',
      );
      // Solo el sello de la cuota recién pagada (la 2) entra con animación; el de la 1 ya estaba.
      const nuevos = raiz().querySelectorAll('.sello-pagada[data-sello-nuevo]');
      expect(nuevos).toHaveLength(1);
      expect(nuevos[0].closest('app-cupon-cuota')?.textContent).toContain('Cuota');
      expect(nuevos[0].closest('app-cupon-cuota')?.querySelector('.cifras.text-2xl')?.textContent).toBe(
        '2',
      );
    });

    it('un pago rechazado por el servidor no marca ningún sello como nuevo', async () => {
      const peticion = await confirmar_();
      peticion.flush(
        { codigo: 'CUOTA_YA_PAGADA', mensaje: 'x', detalles: [] },
        { status: 409, statusText: 'x' },
      );
      await asentar();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      fixture.detectChanges();

      expect(raiz().querySelectorAll('.sello-pagada')).toHaveLength(2);
      expect(raiz().querySelectorAll('.sello-pagada[data-sello-nuevo]')).toHaveLength(0);
    });

    it('si los movimientos ya estaban cargados, también se recargan desde la primera página', async () => {
      [...raiz().querySelectorAll<HTMLButtonElement>('[role=tab]')]
        .find((b) => b.textContent?.includes('Movimientos'))!
        .click();
      fixture.detectChanges();
      backend
        .expectOne(esMovimientos)
        .flush({ items: [movimientoDePrueba()], siguienteCursor: 'c' });
      fixture.detectChanges();

      const peticion = await confirmar_();
      peticion.flush(respuestaPago);
      await asentar();

      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      const recarga = backend.expectOne(esMovimientos);
      expect(recarga.request.params.has('antesDe')).toBe(false);
      recarga.flush({
        items: [movimientoDePrueba({ id: 'nuevo' }), movimientoDePrueba({ id: 'viejo' })],
        siguienteCursor: null,
      });
      fixture.detectChanges();
      expect(raiz().querySelectorAll('app-movimientos-lista ul > li')).toHaveLength(2);
    });

    it('cada intento usa una llave nueva', async () => {
      const primera = await confirmar_();
      const llave1 = primera.request.headers.get('Idempotency-Key');
      primera.flush(respuestaPago);
      await asentar();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      fixture.detectChanges();

      const segunda = await confirmar_();
      const llave2 = segunda.request.headers.get('Idempotency-Key');
      expect(llave1).toMatch(UUID);
      expect(llave2).toMatch(UUID);
      expect(llave2).not.toBe(llave1);
      segunda.flush({ ...respuestaPago, numeroCuota: 3 });
      pedirDetalle().flush(creditoDetalleDePrueba());
    });

    it('sin contexto seguro (http y una IP) el pago también se envía, con su llave', async () => {
      // Ese navegador no tiene `crypto.randomUUID`: antes, pulsar "Pagar cuota" no hacía nada.
      const real = globalThis.crypto;
      vi.stubGlobal('crypto', {
        getRandomValues: (bytes: Uint8Array<ArrayBuffer>) => real.getRandomValues(bytes),
      });
      try {
        const peticion = await confirmar_();
        expect(peticion.request.headers.get('Idempotency-Key')).toMatch(UUID);
        peticion.flush(respuestaPago);
        await asentar();
        pedirDetalle().flush(creditoDetalleDePrueba());
      } finally {
        vi.unstubAllGlobals();
      }
    });

    it('mientras el pago viaja el botón queda ocupado y no se envía un segundo pago', async () => {
      await abrirDialogo();
      botonDelDialogo('Pagar cuota').click();
      await asentar();
      const peticion = backend.expectOne(esPago);

      expect(botonDelDialogo('Pagar cuota').getAttribute('aria-busy')).toBe('true');
      botonDelDialogo('Pagar cuota').click();
      await asentar();
      backend.expectNone(esPago);

      peticion.flush(respuestaPago);
      await asentar();
      pedirDetalle().flush(creditoDetalleDePrueba());
    });

    it('un error de red conserva el diálogo y reintenta con LA MISMA llave', async () => {
      const primera = await confirmar_();
      const llave = primera.request.headers.get('Idempotency-Key');
      primera.error(new ProgressEvent('error'), { status: 0 });
      await asentar();

      expect(dialogoAbierto()).toBe(true);
      expect(panel()!.textContent).toContain('No se pudo registrar el pago');
      expect(panel()!.textContent).toContain(
        'No fue posible conectar con el servidor. Intente de nuevo.',
      );
      expect(botonDelDialogo('Reintentar pago')).toBeDefined();
      backend.expectNone(`/api/creditos/${ID}`); // todavía no se recarga: no se sabe si el pago llegó

      botonDelDialogo('Reintentar pago').click();
      await asentar();
      const reintento = backend.expectOne(esPago);
      expect(reintento.request.headers.get('Idempotency-Key')).toBe(llave);
      reintento.flush(respuestaPago);
      await asentar();

      expect(sonner.success).toHaveBeenCalledTimes(1);
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
    });

    it('si el reintento recibe 409 PAGO_DUPLICADO (el primero sí llegó) avisa y recarga', async () => {
      const primera = await confirmar_();
      primera.error(new ProgressEvent('error'), { status: 0 });
      await asentar();

      botonDelDialogo('Reintentar pago').click();
      await asentar();
      const { cuerpo, opciones } = error('PAGO_DUPLICADO', 'Ya se procesó este pago.', 409);
      backend.expectOne(esPago).flush(cuerpo, opciones);
      await asentar();

      expect(sonner.info).toHaveBeenCalledWith('Este pago ya estaba registrado.');
      expect(sonner.success).not.toHaveBeenCalled();
      expect(dialogoAbierto()).toBe(false);
      expect(raiz().querySelector('z-alert[role=alert]')).toBeNull();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
    });

    it('un 422 CUOTA_FUERA_DE_ORDEN muestra el mensaje del backend, cierra y recarga', async () => {
      const peticion = await confirmar_();
      const { cuerpo, opciones } = error(
        'CUOTA_FUERA_DE_ORDEN',
        'Debe pagar primero la cuota 1.',
        422,
      );
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(dialogoAbierto()).toBe(false);
      const alerta = raiz().querySelector('z-alert[role=alert]')!;
      expect(alerta.textContent).toContain('No se pudo registrar el pago');
      expect(alerta.textContent).toContain('Debe pagar primero la cuota 1.');
      expect(sonner.success).not.toHaveBeenCalled();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 0) }));
      fixture.detectChanges();
      // Tras recargar el calendario, la próxima cuota es la 1.
      expect(raiz().querySelector('[data-testid=cupon-proxima]')?.textContent).toContain(
        'Próxima cuota: 1 de 6',
      );
    });

    it('después de un error de negocio el siguiente intento usa otra llave', async () => {
      const primera = await confirmar_();
      const llave1 = primera.request.headers.get('Idempotency-Key');
      const { cuerpo, opciones } = error(
        'CUOTA_FUERA_DE_ORDEN',
        'Debe pagar primero la cuota 1.',
        422,
      );
      primera.flush(cuerpo, opciones);
      await asentar();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 0) }));
      fixture.detectChanges();

      const segunda = await confirmar_();
      expect(segunda.request.url).toBe(`/api/creditos/${ID}/cuotas/1/pago`);
      expect(segunda.request.headers.get('Idempotency-Key')).not.toBe(llave1);
      segunda.flush({ ...respuestaPago, numeroCuota: 1 });
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) }));
    });

    it('un 409 CUOTA_YA_PAGADA avisa "Esta cuota ya estaba pagada.", cierra y recarga (sin alerta de error)', async () => {
      const peticion = await confirmar_();
      const { cuerpo, opciones } = error('CUOTA_YA_PAGADA', 'La cuota ya fue pagada.', 409);
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(sonner.info).toHaveBeenCalledWith('Esta cuota ya estaba pagada.');
      expect(sonner.success).not.toHaveBeenCalled();
      expect(dialogoAbierto()).toBe(false);
      expect(raiz().querySelector('z-alert[role=alert]')).toBeNull();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      fixture.detectChanges();
      expect(raiz().querySelector('[data-testid=cupon-proxima]')?.textContent).toContain(
        'Próxima cuota: 3 de 6',
      );
    });

    it('un 409 ESTADO_INVALIDO (el crédito ya estaba pagado) muestra el mensaje del backend y recarga', async () => {
      const peticion = await confirmar_();
      const { cuerpo, opciones } = error(
        'ESTADO_INVALIDO',
        'El crédito ya está pagado por completo',
        409,
      );
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(raiz().querySelector('z-alert[role=alert]')?.textContent).toContain(
        'El crédito ya está pagado por completo',
      );
      pedirDetalle().flush(
        creditoDetalleDePrueba({ estado: 'PAGADO', cuotas: cuotasDePrueba(6, 6) }),
      );
    });

    describe('cierre del diálogo', () => {
      const pulsarEscape = () =>
        document.body.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
        );

      it('mientras el pago viaja no se cierra con Escape, ni con "Cancelar", ni con un clic en el fondo', async () => {
        const peticion = await confirmar_();

        pulsarEscape();
        await asentar();
        expect(dialogoAbierto()).toBe(true);

        (botonDelDialogo('Cancelar') as HTMLButtonElement).click();
        overlay().querySelector<HTMLElement>('.cdk-overlay-backdrop')?.click();
        await asentar();
        expect(dialogoAbierto()).toBe(true);
        expect((botonDelDialogo('Cancelar') as HTMLButtonElement).disabled).toBe(true);

        // Al responder, el diálogo sí se cierra (lo cierra el contenedor).
        peticion.flush(respuestaPago);
        await asentar();
        expect(dialogoAbierto()).toBe(false);
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      });

      it('sin petición en curso, Escape sí lo cierra', async () => {
        await abrirDialogo();

        pulsarEscape();
        await asentar();

        expect(dialogoAbierto()).toBe(false);
        backend.expectNone(esPago);
      });

      it('"Cancelar" tras un error de conexión recarga el crédito, y un pago que sí llegó aparece', async () => {
        const primera = await confirmar_();
        primera.error(new ProgressEvent('error'), { status: 0 });
        await asentar();
        backend.expectNone(`/api/creditos/${ID}`); // mientras el diálogo sigue abierto no se recarga

        botonDelDialogo('Cancelar').click();
        await asentar();

        expect(dialogoAbierto()).toBe(false);
        // El pago sí había llegado: el calendario recargado ya trae la cuota 2 pagada.
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
        fixture.detectChanges();
        expect(raiz().querySelectorAll('.sello-pagada')).toHaveLength(2);
        expect(raiz().querySelector('[data-testid=cupon-proxima]')?.textContent).toContain(
          'Próxima cuota: 3 de 6',
        );
      });

      it('"Cancelar" tras un error de conexión también recarga los movimientos ya cargados', async () => {
        [...raiz().querySelectorAll<HTMLButtonElement>('[role=tab]')]
          .find((b) => b.textContent?.includes('Movimientos'))!
          .click();
        fixture.detectChanges();
        backend
          .expectOne(esMovimientos)
          .flush({ items: [movimientoDePrueba({ id: 'viejo' })], siguienteCursor: 'c' });
        fixture.detectChanges();

        const primera = await confirmar_();
        primera.error(new ProgressEvent('error'), { status: 0 });
        await asentar();
        botonDelDialogo('Cancelar').click();
        await asentar();

        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
        const recarga = backend.expectOne(esMovimientos);
        expect(recarga.request.params.has('antesDe')).toBe(false); // empieza por la primera página
        recarga.flush({
          items: [movimientoDePrueba({ id: 'pago-que-llego' }), movimientoDePrueba({ id: 'viejo' })],
          siguienteCursor: null,
        });
        fixture.detectChanges();
        expect(raiz().querySelectorAll('app-movimientos-lista ul > li')).toHaveLength(2);
      });

      it('cerrar sin haber enviado nada ("Cancelar" antes de confirmar) no recarga nada', async () => {
        await abrirDialogo();
        botonDelDialogo('Cancelar').click();
        await asentar();

        backend.expectNone(`/api/creditos/${ID}`);
      });
    });

    describe('Idempotency-Key al cerrar y reabrir tras un error de conexión', () => {
      it('se conserva para la misma cuota: el reintento usa la MISMA llave', async () => {
        const primera = await confirmar_();
        const llave = primera.request.headers.get('Idempotency-Key');
        primera.error(new ProgressEvent('error'), { status: 0 });
        await asentar();
        botonDelDialogo('Cancelar').click();
        await asentar();
        // La recarga muestra que el pago NO llegó: la cuota 2 sigue siendo la próxima.
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) }));
        fixture.detectChanges();

        const segunda = await confirmar_();
        expect(segunda.request.url).toBe(`/api/creditos/${ID}/cuotas/2/pago`);
        expect(segunda.request.headers.get('Idempotency-Key')).toBe(llave);
        segunda.flush(respuestaPago);
        await asentar();
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
        fixture.detectChanges();

        // Con el éxito la llave se descartó: el siguiente pago (cuota 3) usa otra.
        const tercera = await confirmar_();
        expect(tercera.request.url).toBe(`/api/creditos/${ID}/cuotas/3/pago`);
        expect(tercera.request.headers.get('Idempotency-Key')).not.toBe(llave);
        tercera.flush({ ...respuestaPago, numeroCuota: 3 });
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 3) }));
      });

      it('si la próxima cuota ya es otra (el pago sí llegó) se usa una llave nueva', async () => {
        const primera = await confirmar_();
        const llave = primera.request.headers.get('Idempotency-Key');
        primera.error(new ProgressEvent('error'), { status: 0 });
        await asentar();
        botonDelDialogo('Cancelar').click();
        await asentar();
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
        fixture.detectChanges();

        const segunda = await confirmar_();
        expect(segunda.request.url).toBe(`/api/creditos/${ID}/cuotas/3/pago`);
        expect(segunda.request.headers.get('Idempotency-Key')).not.toBe(llave);
        segunda.flush({ ...respuestaPago, numeroCuota: 3 });
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 3) }));
      });

      it('se descarta tras un error de negocio: el intento siguiente usa otra llave', async () => {
        const primera = await confirmar_();
        const llave = primera.request.headers.get('Idempotency-Key');
        primera.error(new ProgressEvent('error'), { status: 0 });
        await asentar();
        // Reintento en el mismo diálogo: ahora el servidor responde con un error de negocio.
        botonDelDialogo('Reintentar pago').click();
        await asentar();
        const { cuerpo, opciones } = error('CUOTA_FUERA_DE_ORDEN', 'Pague la cuota 1.', 422);
        const reintento = backend.expectOne(esPago);
        expect(reintento.request.headers.get('Idempotency-Key')).toBe(llave);
        reintento.flush(cuerpo, opciones);
        await asentar();
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 1) }));
        fixture.detectChanges();

        const siguiente = await confirmar_();
        expect(siguiente.request.headers.get('Idempotency-Key')).not.toBe(llave);
        siguiente.flush(respuestaPago);
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      });
    });

    it('si la recarga de la primera página de movimientos falla, se descarta la lista y el cursor', async () => {
      [...raiz().querySelectorAll<HTMLButtonElement>('[role=tab]')]
        .find((b) => b.textContent?.includes('Movimientos'))!
        .click();
      fixture.detectChanges();
      backend
        .expectOne(esMovimientos)
        .flush({ items: [movimientoDePrueba({ id: 'viejo' })], siguienteCursor: 'cursor-viejo' });
      fixture.detectChanges();
      const cargarMas = () =>
        [...raiz().querySelectorAll('button')].find((b) => b.textContent?.includes('Cargar más'));
      expect(cargarMas()).toBeDefined();

      const peticion = await confirmar_();
      peticion.flush(respuestaPago);
      await asentar();
      pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      backend.expectOne(esMovimientos).error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();

      // Ni lista vieja ni "Cargar más": solo el error con "Reintentar".
      expect(raiz().querySelectorAll('app-movimientos-lista ul > li')).toHaveLength(0);
      expect(cargarMas()).toBeUndefined();
      expect(raiz().querySelector('app-movimientos-lista z-alert')).not.toBeNull();

      const reintentar = [
        ...raiz().querySelectorAll<HTMLButtonElement>('app-movimientos-lista button'),
      ].find((b) => b.textContent?.includes('Reintentar'))!;
      reintentar.click();
      fixture.detectChanges();
      const nueva = backend.expectOne(esMovimientos);
      expect(nueva.request.params.has('antesDe')).toBe(false); // otra vez la primera página
      nueva.flush({ items: [movimientoDePrueba({ id: 'nuevo' })], siguienteCursor: null });
      fixture.detectChanges();
      expect(raiz().querySelectorAll('app-movimientos-lista ul > li')).toHaveLength(1);
    });

    describe('con Openpay como pasarela', () => {
      const URL_OPENPAY = 'https://sandbox-dashboard.openpay.co/paynet-pdf/abc';
      const esInicio = (r: { method: string; url: string }) =>
        r.method === 'POST' && r.url.endsWith('/pago-en-linea');
      const intento = (parcial: Record<string, unknown> = {}) => ({
        intentoId: '9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f',
        creditoId: ID,
        numeroCuota: 2,
        valor: 519_348.94,
        estado: 'PENDIENTE',
        urlPago: URL_OPENPAY,
        motivo: null,
        ...parcial,
      });

      /** Confirma en el diálogo de Openpay y devuelve la petición de inicio. */
      async function iniciar(): Promise<TestRequest> {
        botonDelDialogo('Continuar a Openpay').click();
        await asentar();
        return backend.expectOne(esInicio);
      }

      it('el diálogo muestra el valor que se cobrará y una frase corta sobre la página de Openpay', async () => {
        await abrirDialogo('openpay');

        const dialogo = plano(panel());
        expect(dialogo).toContain('Pagar la cuota 2');
        expect(dialogo).toContain('Tarjeta, PSE o efectivo, en la página segura de Openpay.');
        expect(dialogo).not.toContain('pago simulado');
        expect(dialogo).not.toContain('ambiente de pruebas');
        expect(dialogo).not.toContain('nunca CrediYa');
        expect(panel()!.querySelector('[data-testid=desglose-openpay]')).toBeNull();
        expect(plano(panel()!.querySelector('[data-testid=valor-a-cobrar]')).trim()).toBe('$519.349,00');
        expect(plano(panel()!.querySelector('[data-testid=aviso-redondeo]')).trim()).toBe(
          'Cuota de $519.348,94, redondeada al peso.',
        );
        // Un solo botón principal y ningún separador ni selector.
        expect(panel()!.querySelector('[role=separator]')).toBeNull();
        expect(panel()!.querySelector('input')).toBeNull();
        expect([...panel()!.querySelectorAll('button')].map((b) => plano(b).trim())).toEqual([
          'Cancelar',
          'Continuar a Openpay',
        ]);
        backend.expectNone(esInicio);
      });

      it('sin centavos no hay aviso de redondeo', async () => {
        // Se abre otra página (la del `beforeEach` queda sin usar) con una cuota de valor entero.
        abrirCon(
          creditoDetalleDePrueba({
            cuotas: cuotasDePrueba(6, 1).map((c) => ({ ...c, valor: 500_000 })),
          }),
        );
        await abrirDialogo('openpay');

        expect(plano(panel()!.querySelector('[data-testid=valor-a-cobrar]')).trim()).toBe('$500.000,00');
        expect(panel()!.querySelector('[data-testid=aviso-redondeo]')).toBeNull();
      });

      it('en modo simulado el diálogo no menciona a Openpay y pagar sigue siendo el pago simulado', async () => {
        await abrirDialogo('simulada');

        expect(plano(panel())).not.toContain('Openpay');
        const peticion = await confirmar();
        expect(peticion.request.url).toBe(`/api/creditos/${ID}/cuotas/2/pago`);
        backend.expectNone(esInicio);
        peticion.flush(respuestaPago);
        pedirDetalle().flush(creditoDetalleDePrueba());
      });

      it('la pasarela se pregunta una sola vez por sesión', async () => {
        await abrirDialogo('openpay');
        botonDelDialogo('Cancelar').click();
        await asentar();

        raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
        await asentar();
        backend.expectNone(URL_PASARELA);
        expect(dialogoAbierto()).toBe(true);
      });

      it('si no se puede saber la pasarela se abre el pago simulado y confirmar llama al endpoint simulado', async () => {
        raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
        const { cuerpo, opciones } = error('ERROR_INTERNO', 'Falló la consulta.', 500);
        backend.expectOne(URL_PASARELA).flush(cuerpo, opciones);
        await asentar();

        expect(dialogoAbierto()).toBe(true);
        expect(plano(panel())).toContain('Pago simulado');
        expect(plano(panel())).not.toContain('Openpay');

        const peticion = await confirmar();
        expect(peticion.request.url).toBe(`/api/creditos/${ID}/cuotas/2/pago`);
        expect(peticion.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
        backend.expectNone(esInicio);
        peticion.flush(respuestaPago);
        pedirDetalle().flush(creditoDetalleDePrueba());
      });

      it('el error de la consulta no se guarda: el siguiente clic vuelve a preguntar la pasarela', async () => {
        raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
        const { cuerpo, opciones } = error('ERROR_INTERNO', 'Falló la consulta.', 500);
        backend.expectOne(URL_PASARELA).flush(cuerpo, opciones);
        await asentar();
        botonDelDialogo('Cancelar').click();
        await asentar();

        await abrirDialogo('openpay');
        expect(plano(panel())).toContain('en la página segura de Openpay');
      });

      it('si la consulta temprana falló, el clic vuelve a preguntar y abre el diálogo de Openpay', async () => {
        // La consulta de la carga falla: no se guarda y la pista queda oculta.
        const falla = error('ERROR_INTERNO', 'Falló la consulta.', 500);
        backend.expectOne(URL_PASARELA).flush(falla.cuerpo, falla.opciones);
        await asentar();
        expect(raiz().querySelector('[data-testid=ayuda-pago]')).toBeNull();

        // El clic pregunta otra vez y, con la respuesta, el flujo sigue como siempre.
        await abrirDialogo('openpay');
        expect(dialogoAbierto()).toBe(true);
        expect(plano(panel())).toContain('en la página segura de Openpay');
        expect(plano(raiz().querySelector('[data-testid=ayuda-pago]'))).toContain('Openpay');
      });

      it('si Openpay estaba activo, el 409 PAGO_SIMULADO_DESHABILITADO del pago simulado muestra su mensaje', async () => {
        raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
        const falla = error('ERROR_INTERNO', 'Falló la consulta.', 500);
        backend.expectOne(URL_PASARELA).flush(falla.cuerpo, falla.opciones);
        await asentar();

        const peticion = await confirmar();
        const rechazo = error(
          'PAGO_SIMULADO_DESHABILITADO',
          'El pago simulado está deshabilitado: pague con Openpay.',
          409,
        );
        peticion.flush(rechazo.cuerpo, rechazo.opciones);
        pedirDetalle().flush(creditoDetalleDePrueba());
        await asentar();

        expect(plano(raiz().querySelector('z-alert[role=alert]'))).toContain(
          'El pago simulado está deshabilitado: pague con Openpay.',
        );
      });

      it('mientras el inicio viaja el botón queda ocupado y no se envía otro', async () => {
        await abrirDialogo('openpay');
        const peticion = await iniciar();
        expect(peticion.request.body).toBeNull();
        expect(peticion.request.url).toBe(`/api/creditos/${ID}/cuotas/2/pago-en-linea`);

        const boton = botonDelDialogo('Continuar a Openpay') as HTMLButtonElement;
        expect(boton.getAttribute('aria-busy')).toBe('true');
        boton.click();
        await asentar();
        backend.expectNone(esInicio);

        peticion.flush(intento());
        await asentar();
      });

      it('un intento PENDIENTE con URL https envía el navegador a la página de pago de Openpay', async () => {
        await abrirDialogo('openpay');
        (await iniciar()).flush(intento());
        await asentar();

        expect(navegador.irA).toHaveBeenCalledTimes(1);
        expect(navegador.irA).toHaveBeenCalledWith(URL_OPENPAY);
        // Si el cliente vuelve con "atrás", el botón no queda ocupado para siempre.
        expect(botonDelDialogo('Continuar a Openpay').getAttribute('aria-busy')).toBe('false');
        backend.expectNone(esPago);
      });

      it.each([
        ['una dirección http', 'http://sandbox-dashboard.openpay.co/pago'],
        ['una dirección javascript', 'javascript:alert(1)'],
        ['una ruta relativa', '/creditos/pagos/falso'],
        ['una dirección sin protocolo', 'sandbox-dashboard.openpay.co/pago'],
        ['una dirección vacía', ''],
        ['una dirección nula', null],
      ])('rechaza %s: no navega y muestra un error', async (_nombre, urlPago) => {
        await abrirDialogo('openpay');
        (await iniciar()).flush(intento({ urlPago }));
        await asentar();

        expect(navegador.irA).not.toHaveBeenCalled();
        expect(plano(panel())).toContain('No recibimos una dirección segura para continuar');
        expect(botonDelDialogo('Reintentar')).toBeDefined();
        expect(dialogoAbierto()).toBe(true);
      });

      describe('con un pago ya en curso (PENDIENTE sin URL y con motivo)', () => {
        const MOTIVO =
          'Tiene un pago en efectivo en curso. Puede pagarlo en una tienda hasta el 21 de diciembre a las 6:58 p. m.';

        it('muestra el motivo como aviso informativo, sin navegar, sin error y sin reintento', async () => {
          await abrirDialogo('openpay');
          (await iniciar()).flush(intento({ urlPago: null, motivo: MOTIVO }));
          await asentar();

          expect(navegador.irA).not.toHaveBeenCalled();
          const aviso = panel()!.querySelector('[data-testid=aviso-en-curso]');
          expect(plano(aviso)).toContain('Ya tiene un pago en curso');
          expect(plano(aviso)).toContain(MOTIVO);
          expect(panel()!.querySelector('z-alert[zType=destructive]')).toBeNull();
          expect(plano(panel())).not.toContain('No recibimos una dirección segura');
          expect(plano(panel())).not.toContain('No se pudo iniciar el pago');
          // Solo queda cerrar: no hay botón para pagar ni para reintentar.
          expect(botonDelDialogo('Continuar a Openpay')).toBeUndefined();
          expect(botonDelDialogo('Reintentar')).toBeUndefined();
          expect(botonDelDialogo('Cerrar')).toBeDefined();
          expect(dialogoAbierto()).toBe(true);
          backend.expectNone(esInicio);
        });

        it('al cerrar y volver a abrir, el aviso anterior no queda', async () => {
          await abrirDialogo('openpay');
          (await iniciar()).flush(intento({ urlPago: null, motivo: MOTIVO }));
          await asentar();
          botonDelDialogo('Cerrar')!.click();
          await asentar();

          await abrirDialogo('openpay');
          expect(panel()!.querySelector('[data-testid=aviso-en-curso]')).toBeNull();
          expect(botonDelDialogo('Continuar a Openpay')).toBeDefined();
        });
      });

      it('un intento APROBADO avisa que la cuota ya quedó pagada, cierra el diálogo y recarga', async () => {
        await abrirDialogo('openpay');
        (await iniciar()).flush(intento({ estado: 'APROBADO', urlPago: null }));
        await asentar();

        expect(sonner.success).toHaveBeenCalledWith('La cuota ya quedó pagada.');
        expect(navegador.irA).not.toHaveBeenCalled();
        expect(dialogoAbierto()).toBe(false);
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      });

      it('un intento APROBADO con motivo lo muestra junto al aviso', async () => {
        await abrirDialogo('openpay');
        const motivo = 'La cuota ya estaba pagada; el cobro requiere un reembolso manual.';
        (await iniciar()).flush(intento({ estado: 'APROBADO', urlPago: null, motivo }));
        await asentar();

        expect(sonner.success).toHaveBeenCalledWith('La cuota ya quedó pagada.', {
          description: motivo,
        });
        pedirDetalle().flush(creditoDetalleDePrueba({ cuotas: cuotasDePrueba(6, 2) }));
      });

      it.each([
        [409, 'PAGO_EN_CURSO', 'Ya se está preparando un pago para esta cuota. Intente de nuevo en unos segundos.'],
        [503, 'PASARELA_NO_DISPONIBLE', 'No pudimos comunicarnos con Openpay. Intente de nuevo.'],
        [422, 'CUOTA_FUERA_DE_ORDEN', 'Debe pagar primero la cuota anterior.'],
      ])('un %s %s muestra el mensaje de la API en el diálogo y permite reintentar', async (status, codigo, mensaje) => {
        await abrirDialogo('openpay');
        const { cuerpo, opciones } = error(codigo, mensaje, status);
        (await iniciar()).flush(cuerpo, opciones);
        await asentar();

        expect(plano(panel())).toContain('No se pudo iniciar el pago');
        expect(plano(panel())).toContain(mensaje);
        expect(dialogoAbierto()).toBe(true);
        expect(navegador.irA).not.toHaveBeenCalled();
        const boton = botonDelDialogo('Reintentar') as HTMLButtonElement;
        expect(boton.disabled).toBe(false);

        // Reintentar vuelve a pedir el inicio y, ahora sí, lleva a Openpay.
        boton.click();
        await asentar();
        backend.expectOne(esInicio).flush(intento());
        await asentar();
        expect(navegador.irA).toHaveBeenCalledWith(URL_OPENPAY);
      });

      it('el error del inicio se borra al cerrar el diálogo', async () => {
        await abrirDialogo('openpay');
        const { cuerpo, opciones } = error('PAGO_EN_CURSO', 'Ya se está preparando un pago.', 409);
        (await iniciar()).flush(cuerpo, opciones);
        await asentar();
        botonDelDialogo('Cancelar').click();
        await asentar();

        raiz().querySelector<HTMLButtonElement>('[data-testid=cupon-proxima] button')!.click();
        await asentar();
        expect(plano(panel())).not.toContain('Ya se está preparando un pago.');
        expect(botonDelDialogo('Continuar a Openpay')).toBeDefined();
      });
    });

    /** Abre el diálogo, confirma y devuelve la petición. */
    async function confirmar_(): Promise<TestRequest> {
      await abrirDialogo();
      return confirmar();
    }
  });
});
