import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { errorInterceptor } from '@/core/http/error.interceptor';
import { Solicitud } from '@/features/solicitudes/models/solicitud.model';
import { ZardSonnerService } from '@/shared/components/sonner';
import { solicitudDePrueba } from '@/testing/pruebas';

import { BandejaPage } from './bandeja-page';

const URL = '/api/solicitudes';

describe('BandejaPage', () => {
  const sonner = { success: vi.fn(), info: vi.fn(), error: vi.fn() };
  let fixture: ComponentFixture<BandejaPage>;
  let backend: HttpTestingController;

  const raiz = () => fixture.nativeElement as HTMLElement;
  const plano = (el: Element | null) => (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const overlay = () => document.querySelector('.cdk-overlay-container') as HTMLElement;
  const dialogoDeAprobar = () => overlay().querySelector<HTMLElement>('[role=alertdialog]');
  const dialogoDeRechazo = () => overlay().querySelector<HTMLElement>('[role=dialog]');
  const abierto = (d: HTMLElement | null) => d?.getAttribute('data-state') === 'open';

  /** Petición del listado (o su recarga) para un estado. */
  const listado = (estado = 'PENDIENTE') =>
    backend.expectOne((r) => r.url === URL && r.params.get('estado') === estado);
  const esAccion = (r: { method: string }) => r.method === 'POST';

  const error = (codigo: string, mensaje: string, status: number, detalles: string[] = []) => ({
    cuerpo: { codigo, mensaje, detalles },
    opciones: { status, statusText: 'x' },
  });

  // Dos pendientes: la más antigua es CLI-002 (cuota 34,6 % de sus ingresos); CLI-001 está en 17,3 %.
  const nueva = solicitudDePrueba({
    id: 'p-nueva',
    clienteId: 'CLI-001',
    creadaEn: '2026-12-18T14:30:00.123456Z',
  });
  const antigua = solicitudDePrueba({
    id: 'p-antigua',
    clienteId: 'CLI-002',
    ingresosMensuales: 1_500_000,
    creadaEn: '2026-12-16T09:00:00.123456Z',
  });

  beforeEach(() => {
    Object.values(sonner).forEach((f) => f.mockClear());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: ZardSonnerService, useValue: sonner },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => backend.verify());

  /** Crea la página y la deja esperando la respuesta del listado de pendientes. */
  function abrir(): void {
    fixture = TestBed.createComponent(BandejaPage);
    fixture.detectChanges();
  }

  /** Abre la página y responde las pendientes. */
  function abrirCon(lista: Solicitud[]): void {
    abrir();
    listado().flush(lista);
    fixture.detectChanges();
  }

  async function asentar(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const filas = () => [...raiz().querySelectorAll('table tbody tr')];
  const tarjetas = () => [...raiz().querySelectorAll('ul[aria-label="Solicitudes de crédito"] > li')];
  const botonDe = (contenedor: Element, texto: string) =>
    [...contenedor.querySelectorAll('button')].find((b) =>
      b.textContent?.trim().startsWith(texto),
    ) as HTMLButtonElement | undefined;
  const opcionDeFiltro = (texto: string) =>
    [...raiz().querySelectorAll<HTMLButtonElement>('[data-slot=toggle-group-item]')].find((b) =>
      b.textContent?.includes(texto),
    )!;

  describe('estados de la página', () => {
    it('pide las pendientes y muestra esqueletos en una región status con texto para lectores', () => {
      abrir();

      const carga = raiz().querySelector('[role=status]')!;
      expect(carga.getAttribute('aria-busy')).toBe('true');
      expect(carga.textContent).toContain('Cargando las solicitudes');
      expect(carga.querySelector('.sr-only')).not.toBeNull();
      expect(raiz().querySelectorAll('z-skeleton').length).toBeGreaterThan(0);
      listado('PENDIENTE').flush([]);
    });

    it('un error de conexión muestra la alerta y "Reintentar" vuelve a pedir la lista', () => {
      abrir();
      listado().error(new ProgressEvent('error'), { status: 0 });
      fixture.detectChanges();

      expect(raiz().querySelector('z-alert')?.textContent).toContain(
        'No fue posible cargar las solicitudes',
      );
      botonDe(raiz(), 'Reintentar')!.click();
      fixture.detectChanges();
      listado().flush([nueva]);
      fixture.detectChanges();

      expect(raiz().querySelector('z-alert')).toBeNull();
      expect(filas()).toHaveLength(1);
    });

    it.each([
      ['PENDIENTE', 'Pendientes', 'No hay solicitudes pendientes', 'Cuando un cliente envíe una, aparecerá aquí.'],
      ['APROBADA', 'Aprobadas', 'No hay solicitudes aprobadas', 'aparecerán aquí'],
      ['RECHAZADA', 'Rechazadas', 'No hay solicitudes rechazadas', 'aparecerán aquí'],
    ])('el estado vacío de %s dice qué falta', (estado, opcion, titulo, descripcion) => {
      abrirCon([]);
      if (estado !== 'PENDIENTE') {
        opcionDeFiltro(opcion).click();
        fixture.detectChanges();
        listado(estado).flush([]);
        fixture.detectChanges();
      }

      const vacio = plano(raiz().querySelector('z-empty'));
      expect(vacio).toContain(titulo);
      expect(vacio).toContain(descripcion);
      expect(raiz().querySelector('table')).toBeNull(); // sin tabla ni tarjetas
    });
  });

  describe('lista', () => {
    it('la tabla tiene caption y una fila por solicitud con cliente, monto, plazo, cuota, ingresos y proporción', () => {
      abrirCon([nueva]);

      expect(plano(raiz().querySelector('table caption'))).toContain('Solicitudes de crédito');
      const fila = plano(filas()[0]);
      expect(fila).toContain('CLI-001');
      expect(fila).toContain('$10.000.000,00');
      expect(fila).toContain('24 meses');
      expect(fila).toContain('$519.348,94');
      expect(fila).toContain('$3.000.000,00');
      expect(fila).toContain('17,3 %');
      expect(fila).toContain('En revisión');
      const cabeceras = [...raiz().querySelectorAll('table th')].map((th) => plano(th));
      expect(cabeceras).toEqual([
        'Cliente',
        'Monto',
        'Plazo',
        'Cuota',
        'Ingresos',
        'Cuota / ingresos',
        'Recibida',
        'Estado',
        'Acciones',
      ]);
    });

    it('las tarjetas (pantallas angostas) muestran los mismos datos y las mismas acciones', () => {
      abrirCon([nueva, antigua]);

      expect(tarjetas()).toHaveLength(2);
      const tarjeta = plano(tarjetas()[0]); // la más antigua primero: CLI-002
      expect(tarjeta).toContain('CLI-002');
      expect(tarjeta).toContain('34,6 %');
      expect(tarjeta).toContain('Supera el 30 % de los ingresos');
      expect(botonDe(tarjetas()[1], 'Aprobar')).toBeDefined();
      expect(botonDe(tarjetas()[1], 'Rechazar')).toBeDefined();
    });

    it('"Recibida" es una fecha relativa con la fecha exacta en title y en texto para lectores', () => {
      abrirCon([nueva]);

      const tiempo = filas()[0].querySelector('app-fecha-relativa time')!;
      expect(tiempo.getAttribute('datetime')).toBe(nueva.creadaEn);
      expect(tiempo.getAttribute('title')).toContain('18 de diciembre de 2026');
      expect(tiempo.querySelector('.sr-only')?.textContent).toContain('18 de diciembre de 2026');
    });

    it('las pendientes van de la más antigua a la más reciente', () => {
      abrirCon([nueva, antigua]);

      expect(filas().map((f) => plano(f.querySelector('td')))).toEqual(['CLI-002', 'CLI-001']);
    });

    it('las resueltas van de la resuelta más reciente a la más antigua, con su fecha y el motivo', () => {
      abrirCon([]);
      const vieja = solicitudDePrueba({
        id: 'r1',
        clienteId: 'CLI-010',
        estado: 'RECHAZADA',
        motivoRechazo: 'Ingresos no verificables',
        resueltaEn: '2026-12-10T09:00:00Z',
      });
      const reciente = solicitudDePrueba({
        id: 'r2',
        clienteId: 'CLI-011',
        estado: 'RECHAZADA',
        motivoRechazo: 'Historial insuficiente',
        resueltaEn: '2026-12-17T09:00:00Z',
      });
      opcionDeFiltro('Rechazadas').click();
      fixture.detectChanges();
      listado('RECHAZADA').flush([vieja, reciente]);
      fixture.detectChanges();

      expect(filas().map((f) => plano(f.querySelector('td')))).toEqual(['CLI-011', 'CLI-010']);
      const fila = plano(filas()[0]);
      expect(fila).toContain('Rechazada');
      expect(fila).toContain('Resuelta');
      expect(fila).toContain('Motivo: Historial insuficiente');
      // Las resueltas no tienen acciones.
      expect(botonDe(filas()[0], 'Aprobar')).toBeUndefined();
      expect(botonDe(filas()[0], 'Rechazar')).toBeUndefined();
      expect(filas()[0].querySelector('td:last-child .sr-only')?.textContent).toContain(
        'Sin acciones',
      );
    });
  });

  describe('filtro', () => {
    it('empieza en Pendientes y cada opción pide su estado', () => {
      abrirCon([nueva]);
      expect(opcionDeFiltro('Pendientes').getAttribute('aria-pressed')).toBe('true');
      expect(opcionDeFiltro('Aprobadas').getAttribute('aria-pressed')).toBe('false');

      opcionDeFiltro('Aprobadas').click();
      fixture.detectChanges();
      // Mientras llega la lista nueva no se ven las filas del otro estado: esqueletos.
      expect(filas()).toHaveLength(0);
      expect(raiz().querySelector('[role=status]')).not.toBeNull();
      listado('APROBADA').flush([solicitudDePrueba({ id: 'a1', estado: 'APROBADA' })]);
      fixture.detectChanges();

      expect(filas()).toHaveLength(1);
      expect(plano(filas()[0])).toContain('Aprobada');
      expect(opcionDeFiltro('Aprobadas').getAttribute('aria-pressed')).toBe('true');
      expect(opcionDeFiltro('Pendientes').getAttribute('aria-pressed')).toBe('false');
    });

    it('pulsar de nuevo la opción activa no la apaga ni pide nada', () => {
      abrirCon([nueva]);

      opcionDeFiltro('Pendientes').click();
      fixture.detectChanges();

      backend.expectNone((r) => r.url === URL);
      expect(opcionDeFiltro('Pendientes').getAttribute('aria-pressed')).toBe('true');
      expect(filas()).toHaveLength(1);
    });

    it('si cambia dos veces seguidas, la respuesta lenta de la primera nunca pisa la última', () => {
      abrirCon([nueva]);

      opcionDeFiltro('Aprobadas').click();
      fixture.detectChanges();
      opcionDeFiltro('Rechazadas').click();
      fixture.detectChanges();

      const deAprobadas = listado('APROBADA');
      const deRechazadas = listado('RECHAZADA');
      expect(deAprobadas.cancelled).toBe(true); // la petición vieja se canceló
      expect(deRechazadas.cancelled).toBe(false);
      deRechazadas.flush([
        solicitudDePrueba({ id: 'r1', clienteId: 'CLI-077', estado: 'RECHAZADA', motivoRechazo: 'x' }),
      ]);
      fixture.detectChanges();

      expect(opcionDeFiltro('Rechazadas').getAttribute('aria-pressed')).toBe('true');
      expect(filas().map((f) => plano(f.querySelector('td')))).toEqual(['CLI-077']);
    });

    it('al volver a un filtro vuelve a pedir su lista (no reutiliza una vieja)', () => {
      abrirCon([nueva]);
      opcionDeFiltro('Aprobadas').click();
      fixture.detectChanges();
      listado('APROBADA').flush([]);
      fixture.detectChanges();

      opcionDeFiltro('Pendientes').click();
      fixture.detectChanges();
      listado('PENDIENTE').flush([antigua]);
      fixture.detectChanges();

      expect(filas().map((f) => plano(f.querySelector('td')))).toEqual(['CLI-002']);
    });
  });

  describe('la regla del 30 %', () => {
    /** Una solicitud con la cuota y los ingresos dados (los demás datos no importan). */
    const con = (cuotaMensual: number, ingresosMensuales: number) =>
      solicitudDePrueba({ cuotaMensual, ingresosMensuales });

    it('con exactamente 30 % se puede aprobar y no hay aviso', () => {
      abrirCon([con(1_500_000, 5_000_000)]);

      expect(plano(filas()[0])).toContain('30,0 %');
      expect(plano(filas()[0])).not.toContain('Supera el 30 %');
      expect(botonDe(filas()[0], 'Aprobar')!.disabled).toBe(false);
    });

    it('con 30,01 % Aprobar se deshabilita y se explica con texto visible', () => {
      abrirCon([con(1_500_500, 5_000_000)]);

      const fila = filas()[0];
      expect(plano(fila)).toContain('Supera el 30 % de los ingresos');
      expect(plano(fila)).toContain('No se puede aprobar: la cuota supera el 30 % de los ingresos');
      const aprobar = botonDe(fila, 'Aprobar')!;
      expect(aprobar.disabled).toBe(true);
      // El botón apunta al texto que explica por qué: no depende de un tooltip.
      const describe = aprobar.getAttribute('aria-describedby')!;
      expect(plano(fila.querySelector(`#${describe}`))).toBe('Supera el 30 % de los ingresos');
      // Rechazar sigue disponible.
      expect(botonDe(fila, 'Rechazar')!.disabled).toBe(false);
    });

    it('una solicitud bajo el límite no lleva aviso', () => {
      abrirCon([con(1_499_999.99, 5_000_000)]);
      expect(plano(filas()[0])).not.toContain('Supera el 30 %');
      expect(botonDe(filas()[0], 'Aprobar')!.disabled).toBe(false);
    });

    it('en las tarjetas también se deshabilita y se avisa', () => {
      abrirCon([con(1_500_500, 5_000_000)]);

      expect(plano(tarjetas()[0])).toContain('Supera el 30 % de los ingresos');
      expect(botonDe(tarjetas()[0], 'Aprobar')!.disabled).toBe(true);
    });
  });

  describe('aprobar', () => {
    /** Pulsa "Aprobar" en la primera fila y espera a que abra la confirmación. */
    async function abrirConfirmacion(): Promise<void> {
      botonDe(filas()[0], 'Aprobar')!.click();
      await asentar();
    }

    async function confirmar(): Promise<ReturnType<typeof backend.expectOne>> {
      botonDe(dialogoDeAprobar()!, 'Aprobar solicitud')!.click();
      await asentar();
      return backend.expectOne(esAccion);
    }

    beforeEach(() => abrirCon([nueva]));

    it('pide confirmar con el cliente, el monto, el plazo y la cuota, sin enviar nada todavía', async () => {
      await abrirConfirmacion();

      expect(abierto(dialogoDeAprobar())).toBe(true);
      const texto = plano(dialogoDeAprobar());
      expect(texto).toContain('¿Aprobar la solicitud de CLI-001?');
      expect(texto).toContain('$10.000.000,00');
      expect(texto).toContain('24 meses');
      expect(texto).toContain('$519.348,94');
      backend.expectNone(esAccion);
    });

    it('"Cancelar" cierra sin enviar', async () => {
      await abrirConfirmacion();
      botonDe(dialogoDeAprobar()!, 'Cancelar')!.click();
      await asentar();

      expect(abierto(dialogoDeAprobar())).toBe(false);
      backend.expectNone(esAccion);
    });

    it('éxito: POST sin cuerpo, aviso y recarga de la lista', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      expect(peticion.request.url).toBe(`${URL}/p-nueva/aprobacion`);
      expect(peticion.request.body).toBeNull();
      peticion.flush({ ...nueva, estado: 'APROBADA', resueltaEn: '2026-12-18T15:00:00Z' });
      await asentar();

      expect(sonner.success).toHaveBeenCalledWith(
        'Solicitud aprobada. El cliente verá su crédito en unos segundos.',
      );
      expect(abierto(dialogoDeAprobar())).toBe(false);
      listado('PENDIENTE').flush([]); // la recarga ya no la trae
      fixture.detectChanges();
      expect(raiz().querySelector('z-empty')?.textContent).toContain(
        'No hay solicitudes pendientes',
      );
    });

    it('mientras se envía el botón queda ocupado y el diálogo no se puede cerrar', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();

      const confirmarBtn = botonDe(dialogoDeAprobar()!, 'Aprobar solicitud')!;
      expect(confirmarBtn.getAttribute('aria-busy')).toBe('true');
      expect(botonDe(dialogoDeAprobar()!, 'Cancelar')!.disabled).toBe(true);

      document.body.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
      );
      botonDe(dialogoDeAprobar()!, 'Cancelar')!.click();
      overlay().querySelector<HTMLElement>('.cdk-overlay-backdrop')?.click();
      await asentar();
      expect(abierto(dialogoDeAprobar())).toBe(true);

      // Un segundo clic no envía una segunda petición.
      confirmarBtn.click();
      await asentar();
      backend.expectNone(esAccion);

      peticion.flush({ ...nueva, estado: 'APROBADA' });
      await asentar();
      expect(abierto(dialogoDeAprobar())).toBe(false);
      listado('PENDIENTE').flush([]);
    });

    it('un 422 CAPACIDAD_DE_PAGO_INSUFICIENTE explica la regla del 30 % en una alerta y recarga', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      const { cuerpo, opciones } = error(
        'CAPACIDAD_DE_PAGO_INSUFICIENTE',
        'La cuota supera el 30 % de los ingresos',
        422,
      );
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(abierto(dialogoDeAprobar())).toBe(false);
      const alerta = raiz().querySelector('z-alert[role=alert]')!;
      expect(plano(alerta)).toContain('No se pudo aprobar la solicitud');
      expect(plano(alerta)).toContain('CLI-001');
      expect(plano(alerta)).toContain('30 %');
      expect(sonner.success).not.toHaveBeenCalled();
      listado('PENDIENTE').flush([nueva]);
    });

    it('un 409 ESTADO_INVALIDO avisa que ya fue resuelta y recarga', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      const { cuerpo, opciones } = error('ESTADO_INVALIDO', 'Ya está resuelta', 409);
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(sonner.info).toHaveBeenCalledWith('Esta solicitud ya fue resuelta.');
      expect(abierto(dialogoDeAprobar())).toBe(false);
      expect(raiz().querySelector('z-alert[role=alert]')).toBeNull();
      listado('PENDIENTE').flush([]);
    });

    it('un 409 CONFLICTO_CONCURRENCIA avisa que cambió y recarga', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      const { cuerpo, opciones } = error('CONFLICTO_CONCURRENCIA', 'Cambió', 409);
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(sonner.info).toHaveBeenCalledWith(
        'La solicitud cambió mientras la revisaba; la lista se actualizó.',
      );
      listado('PENDIENTE').flush([nueva]);
    });

    it('un 404 muestra el mensaje del servidor en una alerta y recarga', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      const { cuerpo, opciones } = error('SOLICITUD_NO_ENCONTRADA', 'No existe la solicitud.', 404);
      peticion.flush(cuerpo, opciones);
      await asentar();

      expect(plano(raiz().querySelector('z-alert[role=alert]'))).toContain(
        'No existe la solicitud.',
      );
      listado('PENDIENTE').flush([]);
    });

    it('un error de conexión deja el diálogo abierto con "Reintentar", que repite la aprobación', async () => {
      await abrirConfirmacion();
      const primera = await confirmar();
      primera.error(new ProgressEvent('error'), { status: 0 });
      await asentar();

      expect(abierto(dialogoDeAprobar())).toBe(true);
      expect(plano(dialogoDeAprobar())).toContain(
        'No fue posible conectar con el servidor. Intente de nuevo.',
      );
      expect(botonDe(dialogoDeAprobar()!, 'Reintentar')).toBeDefined();
      backend.expectNone((r) => r.url === URL); // todavía no se recarga

      botonDe(dialogoDeAprobar()!, 'Reintentar')!.click();
      await asentar();
      backend.expectOne(esAccion).flush({ ...nueva, estado: 'APROBADA' });
      await asentar();

      expect(sonner.success).toHaveBeenCalledTimes(1);
      listado('PENDIENTE').flush([]);
    });

    it('cerrar el diálogo tras un error de conexión recarga la lista por si la aprobación llegó', async () => {
      await abrirConfirmacion();
      const peticion = await confirmar();
      peticion.error(new ProgressEvent('error'), { status: 0 });
      await asentar();

      botonDe(dialogoDeAprobar()!, 'Cancelar')!.click();
      await asentar();

      expect(abierto(dialogoDeAprobar())).toBe(false);
      listado('PENDIENTE').flush([]);
    });
  });

  describe('rechazar', () => {
    const area = () => overlay().querySelector<HTMLTextAreaElement>('textarea')!;
    // El botón de envío cambia de texto a "Reintentar" tras un error de conexión: se busca por su tipo.
    const enviarBtn = () => dialogoDeRechazo()!.querySelector<HTMLButtonElement>('button[type=submit]')!;

    async function abrirFormulario(): Promise<void> {
      botonDe(filas()[0], 'Rechazar')!.click();
      await asentar();
    }

    async function escribir(valor: string): Promise<void> {
      area().value = valor;
      area().dispatchEvent(new Event('input', { bubbles: true }));
      await asentar();
    }

    async function enviar(): Promise<void> {
      enviarBtn().click();
      await asentar();
    }

    beforeEach(() => abrirCon([nueva]));

    it('abre un dialog (no un alert-dialog) con el textarea "Motivo del rechazo" y el botón "Rechazar solicitud"', async () => {
      await abrirFormulario();

      expect(abierto(dialogoDeRechazo())).toBe(true);
      expect(dialogoDeAprobar()).toBeNull();
      expect(plano(dialogoDeRechazo())).toContain('Rechazar la solicitud de CLI-001');
      const etiqueta = dialogoDeRechazo()!.querySelector('label')!;
      expect(etiqueta.textContent).toContain('Motivo del rechazo');
      expect(etiqueta.getAttribute('for')).toBe(area().id);
      expect(plano(enviarBtn())).toBe('Rechazar solicitud');
      expect(plano(dialogoDeRechazo())).toContain('0 / 500');
    });

    it('el contador cuenta en vivo lo que se escribe', async () => {
      await abrirFormulario();

      await escribir('Ingresos no verificables');

      expect(plano(dialogoDeRechazo())).toContain('24 / 500');
    });

    it('un motivo vacío o solo de espacios muestra el error y no envía nada', async () => {
      await abrirFormulario();

      await enviar();
      expect(plano(dialogoDeRechazo())).toContain('Escriba el motivo del rechazo.');
      expect(area().getAttribute('aria-invalid')).toBe('true');

      await escribir('    ');
      await enviar();
      expect(plano(dialogoDeRechazo())).toContain('Escriba el motivo del rechazo.');
      backend.expectNone(esAccion);
    });

    it('500 caracteres se aceptan; 501 muestran el error con el contador y no envían', async () => {
      await abrirFormulario();

      await escribir('a'.repeat(501));
      await enviar();
      expect(plano(dialogoDeRechazo())).toContain('El motivo no puede superar 500 caracteres.');
      expect(plano(dialogoDeRechazo())).toContain('501 / 500');
      backend.expectNone(esAccion);

      await escribir('a'.repeat(500));
      expect(plano(dialogoDeRechazo())).not.toContain('no puede superar');
      await enviar();
      const peticion = backend.expectOne(esAccion);
      expect((peticion.request.body as { motivo: string }).motivo).toHaveLength(500);
      peticion.flush({ ...nueva, estado: 'RECHAZADA' });
      await asentar();
      listado('PENDIENTE').flush([]);
    });

    it('éxito: envía el motivo recortado, avisa, cierra y recarga', async () => {
      await abrirFormulario();
      await escribir('  Ingresos no verificables  ');
      await enviar();

      const peticion = backend.expectOne(esAccion);
      expect(peticion.request.url).toBe(`${URL}/p-nueva/rechazo`);
      expect(peticion.request.body).toEqual({ motivo: 'Ingresos no verificables' });
      peticion.flush({ ...nueva, estado: 'RECHAZADA', motivoRechazo: 'Ingresos no verificables' });
      await asentar();

      expect(sonner.success).toHaveBeenCalledWith('Solicitud rechazada.');
      expect(abierto(dialogoDeRechazo())).toBe(false);
      listado('PENDIENTE').flush([]);
    });

    it('el formulario se vacía cada vez que el diálogo se abre', async () => {
      await abrirFormulario();
      await escribir('Un motivo a medias');
      botonDe(dialogoDeRechazo()!, 'Cancelar')!.click();
      await asentar();

      await abrirFormulario();

      expect(area().value).toBe('');
      expect(plano(dialogoDeRechazo())).toContain('0 / 500');
    });

    it('mientras se envía el botón queda ocupado y el diálogo no se cierra con Escape ni "Cancelar"', async () => {
      await abrirFormulario();
      await escribir('Un motivo');
      await enviar();
      const peticion = backend.expectOne(esAccion);

      expect(enviarBtn().getAttribute('aria-busy')).toBe('true');
      document.body.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
      );
      botonDe(dialogoDeRechazo()!, 'Cancelar')!.click();
      await asentar();
      expect(abierto(dialogoDeRechazo())).toBe(true);

      await enviar(); // un segundo envío no manda otra petición
      backend.expectNone(esAccion);

      peticion.flush({ ...nueva, estado: 'RECHAZADA' });
      await asentar();
      expect(abierto(dialogoDeRechazo())).toBe(false);
      listado('PENDIENTE').flush([]);
    });

    it('un 400 DATOS_INVALIDOS muestra sus detalles y deja el diálogo abierto para corregir', async () => {
      await abrirFormulario();
      await escribir('Un motivo');
      await enviar();
      const { cuerpo, opciones } = error(
        'DATOS_INVALIDOS',
        'Los datos enviados no son válidos',
        400,
        ['motivo: no debe estar en blanco'],
      );
      backend.expectOne(esAccion).flush(cuerpo, opciones);
      await asentar();

      expect(abierto(dialogoDeRechazo())).toBe(true);
      expect(plano(dialogoDeRechazo())).toContain('motivo: no debe estar en blanco');
      expect(area().value).toBe('Un motivo'); // lo escrito se conserva

      // Corregir y reenviar funciona.
      await enviar();
      backend.expectOne(esAccion).flush({ ...nueva, estado: 'RECHAZADA' });
      await asentar();
      listado('PENDIENTE').flush([]);
    });

    it('un error de conexión deja el diálogo abierto con "Reintentar" y conserva el motivo', async () => {
      await abrirFormulario();
      await escribir('Un motivo');
      await enviar();
      backend.expectOne(esAccion).error(new ProgressEvent('error'), { status: 0 });
      await asentar();

      expect(abierto(dialogoDeRechazo())).toBe(true);
      expect(plano(dialogoDeRechazo())).toContain(
        'No fue posible conectar con el servidor. Intente de nuevo.',
      );
      expect(plano(enviarBtn())).toBe('Reintentar');
      expect(area().value).toBe('Un motivo');

      await enviar();
      backend.expectOne(esAccion).flush({ ...nueva, estado: 'RECHAZADA' });
      await asentar();
      listado('PENDIENTE').flush([]);
    });

    it.each([
      ['ESTADO_INVALIDO', 'Esta solicitud ya fue resuelta.'],
      [
        'CONFLICTO_CONCURRENCIA',
        'La solicitud cambió mientras la revisaba; la lista se actualizó.',
      ],
    ])('un 409 %s avisa y recarga', async (codigo, aviso) => {
      await abrirFormulario();
      await escribir('Un motivo');
      await enviar();
      const { cuerpo, opciones } = error(codigo, 'x', 409);
      backend.expectOne(esAccion).flush(cuerpo, opciones);
      await asentar();

      expect(sonner.info).toHaveBeenCalledWith(aviso);
      expect(abierto(dialogoDeRechazo())).toBe(false);
      listado('PENDIENTE').flush([]);
    });
  });
});
