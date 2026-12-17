package co.crediya.cartera.application.port.in;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Credito;
import co.crediya.cartera.domain.CreditoId;

/**
 * Puerto de entrada: un cliente consulta un crédito suyo con su calendario de cuotas.
 * Si el crédito no existe o es de otro cliente, responde "no encontrado" (404), sin distinguir los casos.
 */
public interface ObtenerCreditoUseCase {

    Credito obtener(CreditoId id, ClienteId clienteId);
}
