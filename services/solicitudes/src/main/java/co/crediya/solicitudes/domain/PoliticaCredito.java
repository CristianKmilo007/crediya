package co.crediya.solicitudes.domain;

import java.math.BigDecimal;

/**
 * Reglas de la política de crédito del banco: rangos permitidos y capacidad de pago.
 *
 * <p>Se agrupan en una clase propia para que cambiar una regla (por ejemplo, subir el monto máximo)
 * se haga en un único lugar y con sus pruebas. Es una clase de utilidad sin estado.
 */
public final class PoliticaCredito {

    public static final Dinero MONTO_MINIMO = Dinero.pesos(1_000_000);
    public static final Dinero MONTO_MAXIMO = Dinero.pesos(50_000_000);
    public static final int PLAZO_MINIMO_MESES = 6;
    public static final int PLAZO_MAXIMO_MESES = 60;

    /** La cuota mensual no puede superar el 30 % de los ingresos mensuales del cliente. */
    public static final BigDecimal PROPORCION_MAXIMA_CUOTA_SOBRE_INGRESOS = new BigDecimal("0.30");

    private PoliticaCredito() {
    }

    /** Valida monto y plazo; lanza {@link ReglaDeNegocioException} (HTTP 422) si alguno está fuera de rango. */
    public static void validarMontoYPlazo(Dinero monto, PlazoMeses plazo) {
        if (monto.esMenorQue(MONTO_MINIMO) || monto.esMayorQue(MONTO_MAXIMO)) {
            throw new ReglaDeNegocioException(CodigoError.MONTO_FUERA_DE_RANGO,
                    "El monto debe estar entre " + MONTO_MINIMO.valor() + " y " + MONTO_MAXIMO.valor() + " COP");
        }
        if (plazo.meses() < PLAZO_MINIMO_MESES || plazo.meses() > PLAZO_MAXIMO_MESES) {
            throw new ReglaDeNegocioException(CodigoError.PLAZO_FUERA_DE_RANGO,
                    "El plazo debe estar entre " + PLAZO_MINIMO_MESES + " y " + PLAZO_MAXIMO_MESES + " meses");
        }
    }

    /** Indica si la cuota es como máximo el 30 % de los ingresos mensuales (el límite es inclusivo). */
    public static boolean cuotaEsPagable(Dinero cuotaMensual, Dinero ingresosMensuales) {
        BigDecimal limite = ingresosMensuales.valor().multiply(PROPORCION_MAXIMA_CUOTA_SOBRE_INGRESOS);
        return cuotaMensual.valor().compareTo(limite) <= 0;
    }
}
