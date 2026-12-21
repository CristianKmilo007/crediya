import { cuotasDePrueba } from '@/testing/pruebas';

import {
  porcentajePagado,
  presentarMovimiento,
  proximaCuotaPendiente,
  SITUACION_CUOTA,
  situacionDeCuota,
  valorACobrar,
} from './credito.model';

describe('porcentajePagado', () => {
  it('calcula el avance de las cuotas pagadas', () => {
    expect(porcentajePagado(3, 24)).toBe(13);
    expect(porcentajePagado(0, 24)).toBe(0);
    expect(porcentajePagado(24, 24)).toBe(100);
  });

  it('no divide por cero ni pasa de 100', () => {
    expect(porcentajePagado(1, 0)).toBe(0);
    expect(porcentajePagado(30, 24)).toBe(100);
  });
});

describe('presentarMovimiento', () => {
  it('traduce los tipos conocidos y deja los desconocidos tal cual', () => {
    expect(presentarMovimiento('DESEMBOLSO')).toEqual({
      etiqueta: 'Desembolso',
      icono: 'lucideBanknote',
    });
    expect(presentarMovimiento('PAGO')).toEqual({
      etiqueta: 'Pago de cuota',
      icono: 'lucideReceipt',
    });
    expect(presentarMovimiento('AJUSTE').etiqueta).toBe('AJUSTE');
  });
});

describe('proximaCuotaPendiente', () => {
  it('es la primera cuota que no está pagada', () => {
    expect(proximaCuotaPendiente(cuotasDePrueba(6, 2))?.numero).toBe(3);
    expect(proximaCuotaPendiente(cuotasDePrueba(6, 0))?.numero).toBe(1);
  });

  it('es null cuando todas están pagadas', () => {
    expect(proximaCuotaPendiente(cuotasDePrueba(6, 6))).toBeNull();
  });
});

describe('situacionDeCuota', () => {
  const [pagada, pendiente] = cuotasDePrueba(2, 1); // la 1 pagada (2027-01-18) y la 2 pendiente (2027-02-18)

  it('una cuota pagada es PAGADA aunque su fecha haya pasado', () => {
    expect(situacionDeCuota(pagada, '2030-01-01')).toBe(SITUACION_CUOTA.PAGADA);
  });

  it('una pendiente cuya fecha es anterior a hoy está VENCIDA', () => {
    expect(situacionDeCuota(pendiente, '2027-02-19')).toBe(SITUACION_CUOTA.VENCIDA);
  });

  it('una pendiente que vence hoy o más adelante está AL_DIA', () => {
    expect(situacionDeCuota(pendiente, '2027-02-18')).toBe(SITUACION_CUOTA.AL_DIA);
    expect(situacionDeCuota(pendiente, '2027-02-17')).toBe(SITUACION_CUOTA.AL_DIA);
  });
});

describe('valorACobrar', () => {
  it('redondea hacia arriba los centavos: nunca cobra menos que la deuda', () => {
    expect(valorACobrar(519_348.94)).toBe(519_349);
    expect(valorACobrar(936_496.68)).toBe(936_497);
    expect(valorACobrar(100_000.01)).toBe(100_001);
  });

  it.each([
    [519_348.94, 519_349],
    [250_000.5, 250_001],
    [100_000, 100_000],
    [0.01, 1],
  ])('valorACobrar(%s) es %s', (valor, esperado) => {
    expect(valorACobrar(valor)).toBe(esperado);
  });

  it('un valor entero no cambia, ni siquiera con ruido de coma flotante', () => {
    expect(valorACobrar(519_349)).toBe(519_349);
    expect(valorACobrar(100_000.000_000_000_1)).toBe(100_000);
  });
});
