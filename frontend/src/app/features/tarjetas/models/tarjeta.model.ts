/**
 * Una tarjeta guardada en Openpay, tal como la devuelve `GET /api/creditos/tarjetas`.
 *
 * Es solo una referencia: CrediYa nunca recibe ni guarda el número completo, el vencimiento completo ni el CVV.
 * Todos los campos salvo `id` pueden venir `null`, porque Openpay no siempre los informa.
 */
export interface Tarjeta {
  id: string;
  /** Franquicia en minúsculas (`visa`, `mastercard`...). */
  marca: string | null;
  /** Últimos cuatro dígitos. */
  terminacion: string | null;
  titular: string | null;
  mesVencimiento: number | null;
  /** Año de vencimiento (Openpay lo informa con cuatro cifras o con dos). */
  anioVencimiento: number | null;
  banco: string | null;
  /** `credit` o `debit`. */
  tipo: string | null;
}

/** Cuerpo de `POST /api/creditos/tarjetas`: solo referencias que Openpay.js entregó, nunca datos de la tarjeta. */
export interface NuevaTarjeta {
  tokenId: string;
  deviceSessionId: string;
}

/** 404: la tarjeta ya no existe (por ejemplo, se borró desde otra pestaña); conviene recargar la lista. */
export const CODIGO_TARJETA_NO_ENCONTRADA = 'TARJETA_NO_ENCONTRADA';

/** Cuántas tarjetas puede guardar un cliente (el backend responde 409 `TARJETAS_LIMITE` al llegar a este número). */
export const LIMITE_TARJETAS = 10;

/** Texto cuando el cliente ya tiene el máximo de tarjetas (el mismo mensaje que envía el backend). */
export const MENSAJE_LIMITE_TARJETAS =
  'Ya tiene 10 tarjetas guardadas. Borre una para guardar otra.';

/** Nombre del tipo de tarjeta para mostrarlo; `null` si Openpay no lo informa o es un valor desconocido. */
export function nombreTipoTarjeta(tipo: string | null): string | null {
  switch (tipo?.toLowerCase()) {
    case 'credit':
      return 'Crédito';
    case 'debit':
      return 'Débito';
    default:
      return null;
  }
}

/** "MM/AA" del vencimiento, o `null` si falta el mes o el año. Acepta el año con dos o con cuatro cifras. */
export function vencimientoCorto(
  tarjeta: Pick<Tarjeta, 'mesVencimiento' | 'anioVencimiento'>,
): string | null {
  const { mesVencimiento: mes, anioVencimiento: anio } = tarjeta;
  if (mes === null || anio === null) {
    return null;
  }
  return `${String(mes).padStart(2, '0')}/${String(anio % 100).padStart(2, '0')}`;
}
