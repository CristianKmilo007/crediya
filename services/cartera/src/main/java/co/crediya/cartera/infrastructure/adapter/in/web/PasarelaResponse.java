package co.crediya.cartera.infrastructure.adapter.in.web;

/**
 * Respuesta de «qué modo de pago está activo».
 *
 * @param pasarela {@code simulada} u {@code openpay}, en minúsculas
 * @param tarjetas datos con los que el navegador configura Openpay.js para guardar tarjetas, o {@code null} si guardar
 *                 tarjetas no está disponible (modo simulado, u {@code openpay} sin llave pública)
 */
public record PasarelaResponse(String pasarela, Tarjetas tarjetas) {

    /**
     * Datos públicos de Openpay.js. Nunca incluyen la llave privada.
     *
     * @param merchantId   identificador del comercio
     * @param llavePublica llave pública {@code pk_...}
     * @param sandbox      si Openpay.js debe usar el sandbox
     */
    public record Tarjetas(String merchantId, String llavePublica, boolean sandbox) {
    }
}
