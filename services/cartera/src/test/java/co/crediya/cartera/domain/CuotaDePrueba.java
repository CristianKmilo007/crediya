package co.crediya.cartera.domain;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Utilidad de pruebas: calcula la cuota fija francesa C = P · i / (1 − (1 + i)^−n), la misma fórmula que usa el
 * servicio de solicitudes al radicar. Cartera no la calcula en producción (recibe la cuota ya aceptada por el
 * cliente); las pruebas la necesitan para armar créditos con una cuota realista.
 */
final class CuotaDePrueba {

    private CuotaDePrueba() {
    }

    static Dinero cuotaFrancesa(Dinero capital, TasaInteres tasa, int plazoMeses) {
        MathContext precision = MathContext.DECIMAL64;
        BigDecimal i = tasa.mensualFraccion();
        BigDecimal factor = BigDecimal.ONE.add(i).pow(plazoMeses, precision);
        BigDecimal denominador = BigDecimal.ONE.subtract(BigDecimal.ONE.divide(factor, precision), precision);
        return new Dinero(capital.valor().multiply(i, precision).divide(denominador, precision));
    }
}
