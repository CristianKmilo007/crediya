package co.crediya.solicitudes.domain;

/**
 * Plazo de un crédito en meses (número de cuotas).
 *
 * <p>Este objeto solo exige que el plazo sea positivo. El rango permitido por el negocio
 * (6 a 60 meses) lo valida {@link PoliticaCredito}, porque es una regla que puede cambiar,
 * mientras que "un plazo no puede ser cero" es una verdad matemática.
 */
public record PlazoMeses(int meses) {

    public PlazoMeses {
        if (meses <= 0) {
            throw new IllegalArgumentException("El plazo debe ser positivo: " + meses);
        }
    }
}
