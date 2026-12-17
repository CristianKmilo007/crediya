package co.crediya.solicitudes.application.port.in;

import co.crediya.solicitudes.domain.Dinero;
import co.crediya.solicitudes.domain.PlazoMeses;
import co.crediya.solicitudes.domain.Simulacion;

/**
 * Puerto de entrada: simular un crédito con la tasa vigente. Es público y no guarda nada.
 *
 * <p>Los puertos de entrada son las "operaciones" que ofrece la aplicación al mundo exterior
 * (como la interfaz de un servicio de NestJS). El controlador depende de esta interfaz, no de la clase concreta.
 */
public interface SimularCreditoUseCase {

    Simulacion simular(Dinero monto, PlazoMeses plazo);
}
