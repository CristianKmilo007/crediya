package co.crediya.notificaciones.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Suma de dinero en pesos colombianos (COP): nunca nula ni negativa, siempre con 2 decimales (redondeo
 * {@link RoundingMode#HALF_EVEN}). Cada servicio de CrediYa tiene su propia copia de este tipo, sin biblioteca
 * compartida, para poder versionarlos y desplegarlos por separado.
 *
 * <p>Notificaciones no calcula con dinero: solo lo muestra en el texto de los mensajes. Por eso este tipo se limita a
 * validar y a darle formato.
 */
public record Dinero(BigDecimal valor) {

    /** Escala monetaria: pesos con dos decimales. */
    public static final int ESCALA = 2;

    public Dinero {
        if (valor == null) {
            throw new IllegalArgumentException("El valor monetario es obligatorio");
        }
        valor = valor.setScale(ESCALA, RoundingMode.HALF_EVEN);
        if (valor.signum() < 0) {
            throw new IllegalArgumentException("El dinero no puede ser negativo: " + valor);
        }
    }

    public boolean esCero() {
        return valor.signum() == 0;
    }

    /**
     * Formato colombiano para mostrar al cliente: {@code $} delante, punto como separador de miles y coma decimal, con
     * dos decimales. Por ejemplo, {@code $10.000.000,00}.
     *
     * <p>Los símbolos se fijan a mano en lugar de depender de {@code Locale.getDefault()}: el mismo mensaje debe salir
     * igual en el equipo de desarrollo, en un contenedor Linux sin configuración regional y en el servidor de CI.
     * Si se usara la configuración regional por defecto de la JVM, un contenedor en inglés escribiría
     * {@code $10,000,000.00}. {@link DecimalFormat} no es seguro entre hilos, por eso se crea uno nuevo en cada llamada
     * (es barato y evita compartir estado).
     */
    public String comoPesos() {
        DecimalFormatSymbols simbolos = new DecimalFormatSymbols(Locale.ROOT);
        simbolos.setGroupingSeparator('.');
        simbolos.setDecimalSeparator(',');
        DecimalFormat formato = new DecimalFormat("#,##0.00", simbolos);
        return "$" + formato.format(valor);
    }
}
