/**
 * Modelos de los créditos del cliente. Los nombres de campo coinciden con los DTO del servicio cartera
 * (`CreditoResumenResponse`, `CreditoDetalleResponse`, `MovimientosResponse` y `PagoResponse`).
 *
 * Formatos que conviene recordar:
 *  - los montos son números con 2 decimales y `tasaEfectivaAnual` es un porcentaje (24.5 = 24,50 % E.A.);
 *  - `fechaVencimiento` es una FECHA sin hora (`2027-01-18`): nunca se pasa por `new Date()` (ver `fecha.ts`);
 *  - `desembolsadoEn`, `pagadaEn`, `ocurridoEn` y `pagadoEn` son instantes ISO-8601 en UTC.
 */

/** Estados de un crédito (`EstadoCredito` en cartera). */
export const ESTADO_CREDITO = {
  VIGENTE: 'VIGENTE',
  PAGADO: 'PAGADO',
} as const;

export type EstadoCredito = (typeof ESTADO_CREDITO)[keyof typeof ESTADO_CREDITO];

/** Estados de una cuota (`EstadoCuota` en cartera). */
export const ESTADO_CUOTA = {
  PENDIENTE: 'PENDIENTE',
  PAGADA: 'PAGADA',
} as const;

export type EstadoCuota = (typeof ESTADO_CUOTA)[keyof typeof ESTADO_CUOTA];

/** Tipos de movimiento (`TipoMovimiento` en cartera). */
export const TIPO_MOVIMIENTO = {
  DESEMBOLSO: 'DESEMBOLSO',
  PAGO: 'PAGO',
} as const;

export type TipoMovimiento = (typeof TIPO_MOVIMIENTO)[keyof typeof TIPO_MOVIMIENTO];

/** Códigos de error de cartera que las pantallas distinguen. */
export const CODIGO_CREDITO_NO_ENCONTRADO = 'CREDITO_NO_ENCONTRADO';
export const CODIGO_PAGO_DUPLICADO = 'PAGO_DUPLICADO';
/** 409: la cuota ya estaba pagada (otra pestaña, otro intento); se trata como `PAGO_DUPLICADO`. */
export const CODIGO_CUOTA_YA_PAGADA = 'CUOTA_YA_PAGADA';
export const CODIGO_CUOTA_FUERA_DE_ORDEN = 'CUOTA_FUERA_DE_ORDEN';
/** 409: el pago en línea está deshabilitado porque la pasarela activa es la simulada. */
export const CODIGO_PAGO_EN_LINEA_DESHABILITADO = 'PAGO_EN_LINEA_DESHABILITADO';
/** 409 al iniciar: ya se está preparando un pago para esa cuota. */
export const CODIGO_PAGO_EN_CURSO = 'PAGO_EN_CURSO';

/** Pasarela de pago activa en cartera (`GET /api/creditos/pagos/pasarela`). */
export const PASARELA = {
  SIMULADA: 'simulada',
  OPENPAY: 'openpay',
} as const;

export type Pasarela = (typeof PASARELA)[keyof typeof PASARELA];

/**
 * Datos públicos de Openpay que el navegador necesita para leer una tarjeta con Openpay.js. Ninguno es un secreto:
 * la llave pública solo sirve para crear tokens de tarjeta, nunca para cobrar.
 */
export interface ConfigTarjetas {
  merchantId: string;
  llavePublica: string;
  /** `true` cuando Openpay.js debe hablar con el ambiente de pruebas. */
  sandbox: boolean;
}

/**
 * Respuesta de `GET /api/creditos/pagos/pasarela`. `tarjetas` es `null` cuando guardar tarjetas no está
 * disponible: pasarela simulada, o Openpay sin llave pública configurada.
 */
export interface PasarelaActiva {
  pasarela: Pasarela;
  tarjetas: ConfigTarjetas | null;
}

/** Estados de un intento de pago en línea (`EstadoIntentoPago` en cartera). */
export const ESTADO_PAGO_EN_LINEA = {
  PENDIENTE: 'PENDIENTE',
  APROBADO: 'APROBADO',
  RECHAZADO: 'RECHAZADO',
  FALLIDO: 'FALLIDO',
} as const;

export type EstadoPagoEnLinea = (typeof ESTADO_PAGO_EN_LINEA)[keyof typeof ESTADO_PAGO_EN_LINEA];

/**
 * Un intento de pago en línea, respuesta de iniciar y de confirmar (`PagoEnLineaResponse` en cartera).
 *
 *  - `urlPago`: la página de pago de Openpay, donde el cliente elige tarjeta, PSE o efectivo en tienda; solo viene
 *    con un intento PENDIENTE. Es `null` cuando ya hay un pago en curso (por ejemplo, una referencia de efectivo):
 *    entonces no se puede pagar de nuevo;
 *  - `motivo`: la razón de un rechazo o un fallo, un aviso (por ejemplo, una cuota que ya estaba pagada), el último
 *    error de Openpay si el cliente lo intentó en su página y esta sigue abierta, o el aviso de un pago en curso.
 */
export interface PagoEnLinea {
  intentoId: string;
  creditoId: string;
  numeroCuota: number;
  valor: number;
  /** Un valor de `EstadoPagoEnLinea`; `string` por si cartera agrega estados nuevos. */
  estado: string;
  urlPago: string | null;
  motivo: string | null;
}

/**
 * Cuerpo de `POST .../cuotas/{numero}/pago-con-tarjeta`: solo referencias, nunca datos de la tarjeta. La respuesta
 * es un `PagoEnLinea`.
 */
export interface PagoConTarjetaSolicitud {
  tarjetaId: string;
  deviceSessionId: string;
}

/**
 * Valor que Openpay Colombia cobra por una cuota: solo acepta pesos enteros, así que los centavos se redondean
 * hacia arriba y el cobro nunca queda por debajo de la deuda (a lo sumo 0,99 de más).
 */
export function valorACobrar(valor: number): number {
  // Se redondea primero a centavos para que el ruido de la coma flotante (100000,0000000001) no agregue un peso.
  return Math.ceil(Math.round(valor * 100) / 100);
}

/** La cuota que el cliente debe pagar a continuación (en la lista; `null` si el crédito está pagado). */
export interface ProximaCuota {
  numero: number;
  /** Fecha sin hora, `2027-01-18`. */
  fechaVencimiento: string;
  valor: number;
}

/** Un crédito en la lista `GET /api/creditos`. */
export interface CreditoResumen {
  id: string;
  solicitudId: string;
  monto: number;
  saldoPendiente: number;
  cuotaMensual: number;
  plazoMeses: number;
  cuotasPagadas: number;
  /** Un valor de `EstadoCredito`; `string` por si cartera agrega estados nuevos. */
  estado: string;
  desembolsadoEn: string;
  proximaCuota: ProximaCuota | null;
}

/** Una cuota del calendario de un crédito. */
export interface Cuota {
  numero: number;
  /** Fecha sin hora, `2027-01-18`. */
  fechaVencimiento: string;
  valor: number;
  capital: number;
  interes: number;
  /** Un valor de `EstadoCuota`. */
  estado: string;
  /** Instante del pago; `null` mientras la cuota esté pendiente. */
  pagadaEn: string | null;
}

/** El crédito con su calendario completo, `GET /api/creditos/{id}`. */
export interface CreditoDetalle {
  id: string;
  solicitudId: string;
  monto: number;
  saldoPendiente: number;
  tasaEfectivaAnual: number;
  plazoMeses: number;
  cuotaMensual: number;
  estado: string;
  desembolsadoEn: string;
  cuotas: Cuota[];
}

/** Un movimiento del historial: el desembolso o un pago. */
export interface Movimiento {
  id: string;
  /** Un valor de `TipoMovimiento`. */
  tipo: string;
  valor: number;
  saldoDespues: number;
  /** Número de la cuota pagada; `null` en el desembolso. */
  numeroCuota: number | null;
  ocurridoEn: string;
}

/** Una página del historial. `siguienteCursor` se envía como `antesDe` para pedir la siguiente; `null` en la última. */
export interface PaginaMovimientos {
  items: Movimiento[];
  siguienteCursor: string | null;
}

/** Respuesta de un pago exitoso. */
export interface PagoRealizado {
  creditoId: string;
  numeroCuota: number;
  valor: number;
  saldoPendiente: number;
  estadoCredito: string;
  pagadoEn: string;
}

/** Cuántos movimientos se piden por página. */
export const LIMITE_MOVIMIENTOS = 20;

/** Cómo se presenta un tipo de movimiento: texto en español y nombre de un icono de Lucide. */
export interface PresentacionMovimiento {
  etiqueta: string;
  icono: string;
}

const PRESENTACION_MOVIMIENTO: Record<TipoMovimiento, PresentacionMovimiento> = {
  DESEMBOLSO: { etiqueta: 'Desembolso', icono: 'lucideBanknote' },
  PAGO: { etiqueta: 'Pago de cuota', icono: 'lucideReceipt' },
};

/** Presentación de un tipo; uno desconocido se muestra tal cual con un icono genérico. */
export function presentarMovimiento(tipo: string): PresentacionMovimiento {
  return (
    PRESENTACION_MOVIMIENTO[tipo as TipoMovimiento] ?? { etiqueta: tipo, icono: 'lucideCircleDot' }
  );
}

/** Porcentaje (0 a 100) de cuotas pagadas, para la barra de progreso. */
export function porcentajePagado(cuotasPagadas: number, plazoMeses: number): number {
  return plazoMeses > 0 ? Math.min(100, Math.round((cuotasPagadas / plazoMeses) * 100)) : 0;
}

/** Cómo se ve una cuota en el talonario. */
export const SITUACION_CUOTA = {
  PAGADA: 'PAGADA',
  VENCIDA: 'VENCIDA',
  AL_DIA: 'AL_DIA',
} as const;

export type SituacionCuota = (typeof SITUACION_CUOTA)[keyof typeof SITUACION_CUOTA];

/**
 * Situación de una cuota frente a "hoy": pagada, vencida (su fecha de vencimiento es anterior a hoy y no se
 * pagó) o al día. Las dos fechas son de día (`2027-01-18`), así que se comparan como texto: en el formato ISO
 * el orden alfabético es el cronológico. Una cuota que vence hoy todavía no está vencida.
 *
 * @param hoy el día de hoy en Bogotá (`hoyEnBogota(reloj())`)
 */
export function situacionDeCuota(cuota: Cuota, hoy: string): SituacionCuota {
  if (cuota.estado === ESTADO_CUOTA.PAGADA) {
    return SITUACION_CUOTA.PAGADA;
  }
  return cuota.fechaVencimiento < hoy ? SITUACION_CUOTA.VENCIDA : SITUACION_CUOTA.AL_DIA;
}

/**
 * La próxima cuota a pagar: la primera pendiente del calendario. Cartera obliga a pagar en orden, así que
 * solo esa cuota admite el botón "Pagar cuota". `null` si todas están pagadas.
 */
export function proximaCuotaPendiente(cuotas: readonly Cuota[]): Cuota | null {
  return (
    [...cuotas]
      .sort((a, b) => a.numero - b.numero)
      .find((cuota) => cuota.estado !== ESTADO_CUOTA.PAGADA) ?? null
  );
}
