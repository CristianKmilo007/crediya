import { crearUuid } from './uuid';

/** UUID versión 4: el tercer grupo empieza por 4 y el cuarto por 8, 9, a o b. */
const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

/** Simula un navegador sin contexto seguro (`http` y una IP): existe `getRandomValues`, pero no `randomUUID`. */
function sinContextoSeguro(getRandomValues: (bytes: Uint8Array) => Uint8Array): void {
  vi.stubGlobal('crypto', { getRandomValues });
}

describe('crearUuid', () => {
  const real = globalThis.crypto;

  afterEach(() => vi.unstubAllGlobals());

  it('usa crypto.randomUUID cuando el navegador lo ofrece', () => {
    const uuid = '11111111-2222-4333-8444-555555555555';
    vi.stubGlobal('crypto', { randomUUID: () => uuid });
    expect(crearUuid()).toBe(uuid);
  });

  it('sin crypto.randomUUID arma un UUID válido y distinto en cada llamada', () => {
    sinContextoSeguro((bytes) => real.getRandomValues(bytes as Uint8Array<ArrayBuffer>));
    const primero = crearUuid();
    const segundo = crearUuid();
    expect(primero).toMatch(UUID_V4);
    expect(segundo).toMatch(UUID_V4);
    expect(segundo).not.toBe(primero);
  });

  it.each([
    [0x00, '00000000-0000-4000-8000-000000000000'],
    [0xff, 'ffffffff-ffff-4fff-bfff-ffffffffffff'],
  ])('marca la versión y la variante con todos los bytes en %i', (valor, esperado) => {
    sinContextoSeguro((bytes) => bytes.fill(valor));
    expect(crearUuid()).toBe(esperado);
  });
});
