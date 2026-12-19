package co.crediya.cartera.domain;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Una cuota del calendario de pagos. Es una entidad que vive dentro del agregado {@link Credito}: solo se
 * modifica a través de él (el método de pago es privado del paquete, no público).
 *
 * <p>Todo valor cumple {@code valor = capital + interes}. El capital es lo que baja la deuda; el interés es el
 * costo del dinero en ese mes (saldo pendiente × tasa mensual).
 *
 * <p>{@code fechaVencimiento} es una fecha de calendario ({@link LocalDate}, sin hora ni zona): "el 17 de enero".
 * En cambio {@code pagadaEn} es un instante exacto ({@link Instant}) porque registra cuándo ocurrió el pago.
 */
public final class Cuota {

    private final int numero;
    private final LocalDate fechaVencimiento;
    private final Dinero valor;
    private final Dinero capital;
    private final Dinero interes;
    private EstadoCuota estado;
    private Instant pagadaEn;

    Cuota(int numero, LocalDate fechaVencimiento, Dinero valor, Dinero capital, Dinero interes) {
        this(numero, fechaVencimiento, valor, capital, interes, EstadoCuota.PENDIENTE, null);
    }

    private Cuota(int numero, LocalDate fechaVencimiento, Dinero valor, Dinero capital, Dinero interes,
                  EstadoCuota estado, Instant pagadaEn) {
        if (numero < 1) {
            throw new IllegalArgumentException("El número de la cuota empieza en 1: " + numero);
        }
        if (!capital.sumar(interes).equals(valor)) {
            throw new IllegalArgumentException("El valor de la cuota debe ser capital + interés");
        }
        this.numero = numero;
        this.fechaVencimiento = fechaVencimiento;
        this.valor = valor;
        this.capital = capital;
        this.interes = interes;
        this.estado = estado;
        this.pagadaEn = pagadaEn;
    }

    /** Reconstruye una cuota ya guardada. Solo lo usa el adaptador de persistencia. */
    public static Cuota reconstituir(int numero, LocalDate fechaVencimiento, Dinero valor, Dinero capital,
                                     Dinero interes, EstadoCuota estado, Instant pagadaEn) {
        return new Cuota(numero, fechaVencimiento, valor, capital, interes, estado, pagadaEn);
    }

    /** Marca la cuota como pagada. Las validaciones de orden y de estado las hace el crédito, que ve todas las cuotas. */
    void marcarPagada(Instant ahora) {
        this.estado = EstadoCuota.PAGADA;
        this.pagadaEn = ahora;
    }

    public boolean estaPagada() {
        return estado == EstadoCuota.PAGADA;
    }

    public int numero() {
        return numero;
    }

    public LocalDate fechaVencimiento() {
        return fechaVencimiento;
    }

    public Dinero valor() {
        return valor;
    }

    public Dinero capital() {
        return capital;
    }

    public Dinero interes() {
        return interes;
    }

    public EstadoCuota estado() {
        return estado;
    }

    /** Momento del pago; es nulo mientras la cuota esté PENDIENTE. */
    public Instant pagadaEn() {
        return pagadaEn;
    }
}
