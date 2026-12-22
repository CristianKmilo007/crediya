/**
 * Crea un identificador único al azar (UUID versión 4), por ejemplo para la `Idempotency-Key` de un pago.
 *
 * Por qué no se llama a `crypto.randomUUID()` directamente: los navegadores solo lo ofrecen en un "contexto seguro"
 * (`https` o `localhost`). Con la aplicación abierta por `http` y una IP, como la instancia de AWS sin su link
 * `https`, esa función no existe: llamarla lanza un error que el cliente no ve y el botón de pagar parece no hacer
 * nada. `crypto.getRandomValues` sí está disponible en los dos casos y es igual de impredecible, así que con él se
 * arma el mismo identificador.
 *
 * Equivalente en React o NestJS: el paquete `uuid`, que por dentro hace lo mismo.
 */
export function crearUuid(): string {
  if (typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  // La norma (RFC 9562) reserva dos campos: la versión (4 = al azar) y la variante. El resto son bits aleatorios.
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join('-');
}
