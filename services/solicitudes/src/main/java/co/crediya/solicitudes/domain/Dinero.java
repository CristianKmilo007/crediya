package co.crediya.solicitudes.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Objeto de valor que representa una suma de dinero en pesos colombianos (COP).
 *
 * <p>Reglas que garantiza en su constructor compacto (un "record" de Java valida
 * aquí, de modo que es imposible construir un valor inválido):
 * <ul>
 *   <li>Nunca es nulo ni negativo.</li>
 *   <li>Siempre tiene exactamente 2 decimales.</li>
 *   <li>El redondeo es {@link RoundingMode#HALF_EVEN} (el "redondeo bancario"), que
 *       reparte los empates hacia el par más cercano y evita el sesgo acumulado de
 *       redondear siempre hacia arriba.</li>
 * </ul>
 *
 * <p>Equivalente en TypeScript: una clase inmutable {@code Money} con
 * {@code Object.freeze}, pero aquí el compilador impone la inmutabilidad.
 * Se usa {@link BigDecimal} y no {@code double}, porque los números binarios de punto
 * flotante no representan exactamente valores como 0,10 y acumulan errores.
 */
public record Dinero(BigDecimal valor) implements Comparable<Dinero> {

    /** Escala monetaria: pesos con dos decimales. */
    public static final int ESCALA = 2;

    /** Modo de redondeo de toda la aplicación para dinero. */
    public static final RoundingMode REDONDEO = RoundingMode.HALF_EVEN;

    public static final Dinero CERO = new Dinero(BigDecimal.ZERO);

    public Dinero {
        if (valor == null) {
            throw new IllegalArgumentException("El valor monetario es obligatorio");
        }
        valor = valor.setScale(ESCALA, REDONDEO);
        if (valor.signum() < 0) {
            throw new IllegalArgumentException("El dinero no puede ser negativo: " + valor);
        }
    }

    /** Crea dinero a partir de pesos enteros, por ejemplo {@code Dinero.pesos(1_000_000)}. */
    public static Dinero pesos(long pesos) {
        return new Dinero(BigDecimal.valueOf(pesos));
    }

    /** Suma otro valor de dinero. */
    public Dinero sumar(Dinero otro) {
        return new Dinero(valor.add(otro.valor));
    }

    /** Multiplica por una cantidad entera (por ejemplo, la cuota por el número de meses). */
    public Dinero multiplicar(int factor) {
        return new Dinero(valor.multiply(BigDecimal.valueOf(factor)));
    }

    /**
     * Indica si este valor es estrictamente mayor que {@code otro}. Compara con {@code compareTo} y no con
     * {@code equals}, porque {@link BigDecimal#equals} también compara la escala (2.0 no sería igual a 2.00).
     */
    public boolean esMayorQue(Dinero otro) {
        return valor.compareTo(otro.valor) > 0;
    }

    /** Indica si este valor es estrictamente menor que {@code otro} (compara el valor, no la escala). */
    public boolean esMenorQue(Dinero otro) {
        return valor.compareTo(otro.valor) < 0;
    }

    /** Indica si el valor es exactamente cero pesos; las reglas lo usan para rechazar montos o ingresos nulos. */
    public boolean esCero() {
        return valor.signum() == 0;
    }

    @Override
    public int compareTo(Dinero otro) {
        return valor.compareTo(otro.valor);
    }
}
