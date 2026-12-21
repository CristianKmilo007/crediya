package co.crediya.cartera.infrastructure.adapter.in.web;

/**
 * Respuesta de «qué modo de pago está activo».
 *
 * @param pasarela {@code simulada} u {@code openpay}, en minúsculas
 */
public record PasarelaResponse(String pasarela) {
}
