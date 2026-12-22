import { esRutaPublica, returnUrlSeguro, rutaInicio } from './rutas-inicio';

describe('rutas de inicio', () => {
  it('cada rol aterriza en su pantalla', () => {
    expect(rutaInicio('CLIENTE')).toBe('/solicitudes');
    expect(rutaInicio('ANALISTA')).toBe('/analista');
  });

  it('reconoce las rutas públicas ignorando query y fragmento', () => {
    expect(esRutaPublica('/')).toBe(true);
    expect(esRutaPublica('/?monto=1')).toBe(true);
    expect(esRutaPublica('/ingresar?returnUrl=%2Fcreditos')).toBe(true);
    expect(esRutaPublica('/creditos')).toBe(false);
  });

  it('solo acepta returnUrl internos (evita el redireccionamiento abierto)', () => {
    expect(returnUrlSeguro('/solicitudes?monto=5000000&plazo=12')).toBe(
      '/solicitudes?monto=5000000&plazo=12',
    );
    expect(returnUrlSeguro('https://sitio-malo.com')).toBeNull();
    expect(returnUrlSeguro('//sitio-malo.com')).toBeNull();
    expect(returnUrlSeguro('/\\sitio-malo.com')).toBeNull();
    expect(returnUrlSeguro('')).toBeNull();
    expect(returnUrlSeguro('javascript:alert(1)')).toBeNull();
    expect(returnUrlSeguro('creditos/pagos/1')).toBeNull();
    expect(returnUrlSeguro(undefined)).toBeNull();
  });

  it('acepta la dirección de retorno de Openpay, con o sin parámetros de consulta', () => {
    const ruta = '/creditos/pagos/9f1c2d3e-4a5b-4c6d-8e7f-0a1b2c3d4e5f';
    expect(returnUrlSeguro(ruta)).toBe(ruta);
    expect(returnUrlSeguro(`${ruta}?id=abc123`)).toBe(`${ruta}?id=abc123`);
  });
});
