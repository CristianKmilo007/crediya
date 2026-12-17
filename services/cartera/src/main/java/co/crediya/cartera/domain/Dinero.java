package co.crediya.cartera.domain;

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
 * <p>Cada servicio de CrediYa tiene su propia copia de este tipo: no existe una biblioteca compartida,
 * a propósito, para que los servicios se puedan versionar y desplegar de forma independiente.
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

    /**
     * Resta otro valor de dinero. Como el dinero nunca es negativo, restar más de lo que hay lanza
     * {@link IllegalArgumentException}: es un error de programación (o una cuota mal calculada), no una regla de negocio.
     */
    public Dinero restar(Dinero otro) {
        return new Dinero(valor.subtract(otro.valor));
    }

    /**
     * Multiplica por un factor decimal (por ejemplo, el saldo por la tasa mensual) y redondea el resultado
     * a 2 decimales con HALF_EVEN.
     */
    public Dinero multiplicarPor(BigDecimal factor) {
        return new Dinero(valor.multiply(factor));
    }

    public boolean esMayorQue(Dinero otro) {
        return valor.compareTo(otro.valor) > 0;
    }

    public boolean esMenorQue(Dinero otro) {
        return valor.compareTo(otro.valor) < 0;
    }

    public boolean esCero() {
        return valor.signum() == 0;
    }

    @Override
    public int compareTo(Dinero otro) {
        return valor.compareTo(otro.valor);
    }
}
