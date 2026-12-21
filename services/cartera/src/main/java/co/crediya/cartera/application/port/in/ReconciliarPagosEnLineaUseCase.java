package co.crediya.cartera.application.port.in;

/**
 * Puerto de entrada: revisar los pagos en línea pendientes a los que el cliente no volvió (por ejemplo, porque cerró la
 * pestaña antes de que la pasarela lo redirigiera) y confirmarlos con la pasarela. Lo invoca un componente programado
 * de infraestructura; no tiene cliente autenticado, es una tarea del sistema.
 */
public interface ReconciliarPagosEnLineaUseCase {

    /** Hace una pasada sobre los intentos pendientes y devuelve cuántos revisó y qué pasó con ellos. */
    Resumen reconciliar();

    /**
     * Resultado de una pasada.
     *
     * @param revisados intentos pendientes que se consultaron
     * @param cambiados intentos que dejaron de estar pendientes (aprobados, rechazados o vencidos)
     * @param fallidos  intentos que no se pudieron revisar (pasarela caída u otro error); se reintentan en la próxima
     *                  pasada
     */
    record Resumen(int revisados, int cambiados, int fallidos) {
    }
}
