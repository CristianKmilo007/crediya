package co.crediya.cartera.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Tasa de interés efectiva anual (E.A.), expresada como porcentaje: 24,50 significa 24,50 % E.A.
 *
 * <p>Los créditos se cobran por meses, así que la tasa anual se convierte en tasa mensual
 * equivalente con la fórmula (1 + EA)^(1/12) − 1. Esta conversión es la "equivalente" y no
 * EA / 12, porque la tasa efectiva ya incluye la capitalización del interés.
 *
 * <p>Cartera la recibe ya fijada en el evento {@code solicitud.aprobada}: es la tasa que el cliente aceptó
 * al radicar la solicitud, aunque la tasa vigente haya cambiado después.
 *
 * @param efectivaAnualPorcentaje porcentaje E.A. con dos decimales, mayor que 0 y menor que 100
 */
public record TasaInteres(BigDecimal efectivaAnualPorcentaje) {

    /** Decimales con los que se guarda la tasa mensual (fracción): al menos 10, aquí 12. */
    public static final int ESCALA_TASA_MENSUAL = 12;

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    public TasaInteres {
        if (efectivaAnualPorcentaje == null) {
            throw new IllegalArgumentException("La tasa efectiva anual es obligatoria");
        }
        efectivaAnualPorcentaje = efectivaAnualPorcentaje.setScale(2, RoundingMode.HALF_EVEN);
        if (efectivaAnualPorcentaje.signum() <= 0 || efectivaAnualPorcentaje.compareTo(CIEN) >= 0) {
            throw new IllegalArgumentException(
                    "La tasa efectiva anual debe ser mayor que 0 y menor que 100: " + efectivaAnualPorcentaje);
        }
    }

    /** Atajo para pruebas y datos de ejemplo: {@code TasaInteres.deTexto("24.50")}. */
    public static TasaInteres deTexto(String porcentaje) {
        return new TasaInteres(new BigDecimal(porcentaje));
    }

    /**
     * Tasa mensual equivalente como fracción (por ejemplo 0,018429...), con 12 decimales.
     *
     * <p>{@link Math#pow} trabaja en {@code double} (unos 15 dígitos significativos). Con 12 decimales
     * el error es de ~1e-13 sobre la tasa, lo que en una cuota de millones de pesos es de
     * fracciones de centavo, absorbidas por el redondeo a 2 decimales.
     */
    public BigDecimal mensualFraccion() {
        double anual = efectivaAnualPorcentaje.doubleValue() / 100.0;
        double mensual = Math.pow(1.0 + anual, 1.0 / 12.0) - 1.0;
        return BigDecimal.valueOf(mensual).setScale(ESCALA_TASA_MENSUAL, RoundingMode.HALF_EVEN);
    }

    /** Tasa mensual como porcentaje con 4 decimales, tal como se muestra en la API (1,8429). */
    public BigDecimal mensualPorcentaje() {
        return mensualFraccion().multiply(CIEN).setScale(4, RoundingMode.HALF_EVEN);
    }
}
