package co.crediya.solicitudes.domain;

/**
 * Resultado de simular un crédito: lo que pagaría el cliente sin comprometerse a nada.
 * No se guarda; se calcula cada vez con la tasa vigente.
 *
 * @param totalAPagar cuota mensual multiplicada por el número de cuotas
 */
public record Simulacion(Dinero monto, PlazoMeses plazo, TasaInteres tasa, Dinero cuotaMensual, Dinero totalAPagar) {

    /** Valida el monto y el plazo contra la política y calcula la cuota con la tasa recibida. */
    public static Simulacion calcular(Dinero monto, PlazoMeses plazo, TasaInteres tasa) {
        PoliticaCredito.validarMontoYPlazo(monto, plazo);
        Dinero cuota = CalculadoraCuota.calcular(monto, tasa, plazo);
        return new Simulacion(monto, plazo, tasa, cuota, cuota.multiplicar(plazo.meses()));
    }
}
