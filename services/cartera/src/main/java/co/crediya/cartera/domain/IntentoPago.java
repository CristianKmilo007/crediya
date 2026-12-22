package co.crediya.cartera.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * Un intento de pagar una cuota por una pasarela en línea (por ejemplo Openpay). Registra qué se intentó cobrar, a
 * quién y en qué punto va el cobro; no aplica el pago a la cuota, de eso se encarga el crédito cuando la pasarela
 * confirma.
 *
 * <p>Ciclo de vida (los estados finales no se reabren):
 * <pre>
 *   PENDIENTE --aprobar--------> APROBADO
 *   PENDIENTE --rechazar-------> RECHAZADO
 *   PENDIENTE --marcarFallido--> FALLIDO
 * </pre>
 *
 * <p>{@link #aprobar(Instant)} y {@link #rechazar(String, Instant)} son idempotentes: repetirlos sobre un intento que
 * ya está en ese mismo estado no cambia nada y devuelve {@code false}. Así una confirmación repetida (el cliente
 * recarga la página, o coincide con el reconciliador) no se trata como error. Cualquier otra transición inválida lanza
 * {@link ConflictoDeEstadoException} con el código {@link CodigoError#INTENTO_PAGO_ESTADO_INVALIDO}.
 *
 * <p>Es una clase de Java puro, sin anotaciones de framework, y no tiene setters: solo cambia mediante sus métodos de
 * negocio, y cada transición actualiza {@code actualizadoEn}.
 */
public final class IntentoPago {

    /** Longitud máxima de {@code pasarela}; coincide con la columna {@code pasarela VARCHAR(30)}. */
    public static final int MAX_PASARELA = 30;
    /** Longitud máxima de {@code transaccionId}; coincide con la columna {@code transaccion_id VARCHAR(100)}. */
    public static final int MAX_TRANSACCION_ID = 100;
    /** Longitud máxima de {@code urlPago}; coincide con la columna {@code url_pago VARCHAR(500)}. */
    public static final int MAX_URL_PAGO = 500;
    /** Longitud máxima de {@code motivo}; coincide con la columna {@code motivo VARCHAR(255)}. */
    public static final int MAX_MOTIVO = 255;

    private final IntentoPagoId id;
    private final CreditoId creditoId;
    private final ClienteId clienteId;
    private final int numeroCuota;
    private final Dinero valor;
    private final String pasarela;
    private final MetodoPagoIntento metodoPago;
    private final Instant creadoEn;
    private EstadoIntentoPago estado;
    private String transaccionId;
    private String urlPago;
    private String motivo;
    private Instant actualizadoEn;

    private IntentoPago(IntentoPagoId id, CreditoId creditoId, ClienteId clienteId, int numeroCuota, Dinero valor,
                        String pasarela, MetodoPagoIntento metodoPago, EstadoIntentoPago estado,
                        String transaccionId, String urlPago, String motivo, Instant creadoEn,
                        Instant actualizadoEn) {
        if (id == null || creditoId == null || clienteId == null || valor == null || estado == null
                || metodoPago == null || creadoEn == null || actualizadoEn == null) {
            throw new IllegalArgumentException("Faltan datos obligatorios del intento de pago");
        }
        if (numeroCuota < 1) {
            throw new IllegalArgumentException("El número de la cuota empieza en 1: " + numeroCuota);
        }
        if (valor.esCero()) {
            throw new IllegalArgumentException("El valor del intento de pago debe ser mayor que cero");
        }
        if (pasarela == null || pasarela.isBlank()) {
            throw new IllegalArgumentException("La pasarela del intento de pago es obligatoria");
        }
        limitar("La pasarela", pasarela, MAX_PASARELA);
        if (transaccionId != null) {
            limitar("El identificador de la transacción", transaccionId, MAX_TRANSACCION_ID);
        }
        if (urlPago != null) {
            limitar("La URL de pago", urlPago, MAX_URL_PAGO);
        }
        if (motivo != null) {
            limitar("El motivo", motivo, MAX_MOTIVO);
        }
        this.id = id;
        this.creditoId = creditoId;
        this.clienteId = clienteId;
        this.numeroCuota = numeroCuota;
        this.valor = valor;
        this.pasarela = pasarela;
        this.metodoPago = metodoPago;
        this.estado = estado;
        this.transaccionId = transaccionId;
        this.urlPago = urlPago;
        this.motivo = motivo;
        this.creadoEn = creadoEn;
        this.actualizadoEn = actualizadoEn;
    }

    /** Inicia un intento nuevo de la página de pago: nace PENDIENTE y todavía sin cobro en la pasarela. */
    public static IntentoPago iniciar(IntentoPagoId id, CreditoId creditoId, ClienteId clienteId, int numeroCuota,
                                      Dinero valor, String pasarela, Instant ahora) {
        return iniciar(id, creditoId, clienteId, numeroCuota, valor, pasarela, MetodoPagoIntento.PAGINA, ahora);
    }

    /** Inicia un intento nuevo con el método de pago indicado: nace PENDIENTE y todavía sin cobro en la pasarela. */
    public static IntentoPago iniciar(IntentoPagoId id, CreditoId creditoId, ClienteId clienteId, int numeroCuota,
                                      Dinero valor, String pasarela, MetodoPagoIntento metodoPago, Instant ahora) {
        return new IntentoPago(id, creditoId, clienteId, numeroCuota, valor, pasarela, metodoPago,
                EstadoIntentoPago.PENDIENTE, null, null, null, ahora, ahora);
    }

    /** Reconstruye un intento ya guardado de la página de pago. */
    public static IntentoPago reconstituir(IntentoPagoId id, CreditoId creditoId, ClienteId clienteId,
                                           int numeroCuota, Dinero valor, String pasarela, EstadoIntentoPago estado,
                                           String transaccionId, String urlPago, String motivo, Instant creadoEn,
                                           Instant actualizadoEn) {
        return reconstituir(id, creditoId, clienteId, numeroCuota, valor, pasarela, MetodoPagoIntento.PAGINA, estado,
                transaccionId, urlPago, motivo, creadoEn, actualizadoEn);
    }

    /** Reconstruye un intento ya guardado. Solo lo usa el adaptador de persistencia. */
    public static IntentoPago reconstituir(IntentoPagoId id, CreditoId creditoId, ClienteId clienteId,
                                           int numeroCuota, Dinero valor, String pasarela,
                                           MetodoPagoIntento metodoPago, EstadoIntentoPago estado,
                                           String transaccionId, String urlPago, String motivo, Instant creadoEn,
                                           Instant actualizadoEn) {
        return new IntentoPago(id, creditoId, clienteId, numeroCuota, valor, pasarela, metodoPago, estado,
                transaccionId, urlPago, motivo, creadoEn, actualizadoEn);
    }

    /**
     * Registra el cobro creado en la pasarela: su identificador y la URL del formulario de pago. Solo se permite
     * mientras el intento está PENDIENTE y una única vez; ambos valores son obligatorios.
     *
     * @throws ConflictoDeEstadoException si el intento no está PENDIENTE o ya tiene un cobro registrado
     */
    public void registrarCobro(String transaccionId, String urlPago, Instant ahora) {
        if (transaccionId == null || transaccionId.isBlank() || urlPago == null || urlPago.isBlank()) {
            throw new IllegalArgumentException("El identificador de la transacción y la URL de pago son obligatorios");
        }
        registrar(transaccionId, urlPago, ahora);
    }

    /**
     * Registra el cobro de un intento con tarjeta guardada. A diferencia de {@link #registrarCobro}, la URL es
     * opcional: un cobro con tarjeta solo trae una página (la del 3D Secure) cuando el banco la pide. Un cobro sin URL
     * sigue siendo un cobro registrado ({@link #tieneCobro()}), y por eso lo confirman la página de retorno y el
     * reconciliador.
     *
     * <p>El identificador puede ser provisional cuando no se supo la respuesta de la pasarela (ver
     * {@code PagarConTarjetaService}): el cobro se encuentra por la referencia del intento, no por este valor.
     *
     * @throws ConflictoDeEstadoException si el intento no está PENDIENTE o ya tiene un cobro registrado
     */
    public void registrarCobroDeTarjeta(String transaccionId, String urlPago, Instant ahora) {
        if (transaccionId == null || transaccionId.isBlank()) {
            throw new IllegalArgumentException("El identificador de la transacción es obligatorio");
        }
        registrar(transaccionId, urlPago == null || urlPago.isBlank() ? null : urlPago, ahora);
    }

    /**
     * Reemplaza el cobro ya registrado de un intento con tarjeta guardada por el que la pasarela informó, y fija la URL
     * del 3D Secure si la hay (sin URL, la borra). Sirve cuando el cobro se registró antes de conocer la respuesta de la
     * pasarela, con un identificador provisional. Solo se permite mientras el intento está PENDIENTE y ya tiene un cobro;
     * quien decide cuándo usarlo es la aplicación.
     *
     * @throws ConflictoDeEstadoException si el intento no está PENDIENTE o todavía no tiene un cobro registrado
     */
    public void actualizarCobro(String transaccionId, String urlPago, Instant ahora) {
        if (transaccionId == null || transaccionId.isBlank()) {
            throw new IllegalArgumentException("El identificador de la transacción es obligatorio");
        }
        limitar("El identificador de la transacción", transaccionId, MAX_TRANSACCION_ID);
        String url = urlPago == null || urlPago.isBlank() ? null : urlPago;
        if (url != null) {
            limitar("La URL de pago", url, MAX_URL_PAGO);
        }
        if (estado != EstadoIntentoPago.PENDIENTE) {
            throw transicionInvalida("actualizar el cobro");
        }
        if (!tieneCobro()) {
            throw new ConflictoDeEstadoException(CodigoError.INTENTO_PAGO_ESTADO_INVALIDO,
                    "El intento de pago " + id + " todavía no tiene un cobro registrado");
        }
        this.transaccionId = transaccionId;
        this.urlPago = url;
        this.actualizadoEn = ahora;
    }

    private void registrar(String transaccionId, String urlPago, Instant ahora) {
        limitar("El identificador de la transacción", transaccionId, MAX_TRANSACCION_ID);
        if (urlPago != null) {
            limitar("La URL de pago", urlPago, MAX_URL_PAGO);
        }
        if (estado != EstadoIntentoPago.PENDIENTE) {
            throw transicionInvalida("registrar el cobro");
        }
        if (tieneCobro()) {
            throw new ConflictoDeEstadoException(CodigoError.INTENTO_PAGO_ESTADO_INVALIDO,
                    "El intento de pago " + id + " ya tiene un cobro registrado");
        }
        this.transaccionId = transaccionId;
        this.urlPago = urlPago;
        this.actualizadoEn = ahora;
    }

    /**
     * La pasarela confirmó el cobro. PENDIENTE pasa a APROBADO y devuelve {@code true}; si ya estaba APROBADO no hace
     * nada y devuelve {@code false} (idempotente), de modo que quien confirme dos veces no aplique el pago dos veces.
     *
     * @throws ConflictoDeEstadoException si el intento está RECHAZADO o FALLIDO
     */
    public boolean aprobar(Instant ahora) {
        return aprobar(null, ahora);
    }

    /**
     * Igual que {@link #aprobar(Instant)}, pero deja una nota en {@code motivo}. Se usa cuando la pasarela cobró y aun
     * así el pago no se pudo aplicar a la cuota (por ejemplo, porque ya estaba pagada), para que quede escrito que el
     * cobro necesita atención manual. La nota se <b>trunca</b> si supera {@value #MAX_MOTIVO} caracteres. Si el intento
     * ya estaba APROBADO no cambia nada, tampoco la nota.
     *
     * @throws ConflictoDeEstadoException si el intento está RECHAZADO o FALLIDO
     */
    public boolean aprobar(String motivo, Instant ahora) {
        if (estado == EstadoIntentoPago.APROBADO) {
            return false;
        }
        if (estado != EstadoIntentoPago.PENDIENTE) {
            throw transicionInvalida("aprobar");
        }
        this.estado = EstadoIntentoPago.APROBADO;
        this.motivo = truncar(motivo);
        this.actualizadoEn = ahora;
        return true;
    }

    /**
     * La pasarela rechazó el cobro. PENDIENTE pasa a RECHAZADO y devuelve {@code true}; si ya estaba RECHAZADO no hace
     * nada y devuelve {@code false} (idempotente). El motivo es opcional; si supera {@value #MAX_MOTIVO} caracteres
     * se <b>trunca</b> (no se rechaza), porque el texto viene de la pasarela y no debe impedir registrar el rechazo.
     *
     * @throws ConflictoDeEstadoException si el intento está APROBADO o FALLIDO
     */
    public boolean rechazar(String motivo, Instant ahora) {
        if (estado == EstadoIntentoPago.RECHAZADO) {
            return false;
        }
        if (estado != EstadoIntentoPago.PENDIENTE) {
            throw transicionInvalida("rechazar");
        }
        this.estado = EstadoIntentoPago.RECHAZADO;
        this.motivo = truncar(motivo);
        this.actualizadoEn = ahora;
        return true;
    }

    /**
     * No se pudo crear el cobro en la pasarela (error técnico). PENDIENTE pasa a FALLIDO. El motivo se trunca igual
     * que en {@link #rechazar(String, Instant)}.
     *
     * @throws ConflictoDeEstadoException si el intento no está PENDIENTE
     */
    public void marcarFallido(String motivo, Instant ahora) {
        if (estado != EstadoIntentoPago.PENDIENTE) {
            throw transicionInvalida("marcar como fallido");
        }
        this.estado = EstadoIntentoPago.FALLIDO;
        this.motivo = truncar(motivo);
        this.actualizadoEn = ahora;
    }

    /**
     * Indica si otra petición puede dar este intento por abandonado y reemplazarlo. Solo ocurre cuando está PENDIENTE,
     * todavía no tiene cobro y se creó hace más que {@code espera}: antes de ese plazo la petición que lo creó puede
     * seguir esperando la respuesta de la pasarela, y reemplazarlo dejaría un cobro sin ningún intento que lo registre.
     * El plazo debe ser mayor que los tiempos de espera de la pasarela.
     *
     * @param ahora instante actual
     * @param espera tiempo mínimo, contado desde la creación, antes de poder reclamarlo
     * @return {@code true} si {@code creadoEn + espera} es anterior a {@code ahora}
     */
    public boolean puedeReclamarse(Instant ahora, Duration espera) {
        return estaPendiente() && !tieneCobro() && creadoEn.plus(espera).isBefore(ahora);
    }

    public boolean estaPendiente() {
        return estado == EstadoIntentoPago.PENDIENTE;
    }

    /** Indica si ya se registró el cobro en la pasarela (es decir, si hay identificador de transacción). */
    public boolean tieneCobro() {
        return transaccionId != null;
    }

    public IntentoPagoId id() {
        return id;
    }

    public CreditoId creditoId() {
        return creditoId;
    }

    public ClienteId clienteId() {
        return clienteId;
    }

    public int numeroCuota() {
        return numeroCuota;
    }

    public Dinero valor() {
        return valor;
    }

    public String pasarela() {
        return pasarela;
    }

    /** Cómo se paga el intento: en la página de la pasarela o con una tarjeta guardada. */
    public MetodoPagoIntento metodoPago() {
        return metodoPago;
    }

    public EstadoIntentoPago estado() {
        return estado;
    }

    /** Identificador del cobro en la pasarela; es nulo hasta que se registra el cobro. */
    public String transaccionId() {
        return transaccionId;
    }

    /**
     * URL del formulario de pago de la pasarela (o de la página de 3D Secure en un cobro con tarjeta guardada); es nula
     * hasta que se registra el cobro y también en un cobro con tarjeta que no pidió 3D Secure.
     */
    public String urlPago() {
        return urlPago;
    }

    /** Motivo del rechazo o del fallo, o la nota de un cobro aprobado que requiere atención; es nulo si no hay nada que explicar. */
    public String motivo() {
        return motivo;
    }

    public Instant creadoEn() {
        return creadoEn;
    }

    public Instant actualizadoEn() {
        return actualizadoEn;
    }

    private ConflictoDeEstadoException transicionInvalida(String accion) {
        return new ConflictoDeEstadoException(CodigoError.INTENTO_PAGO_ESTADO_INVALIDO,
                "No se puede " + accion + " el intento de pago " + id + " porque está " + estado);
    }

    private static void limitar(String nombre, String texto, int maximo) {
        if (texto.length() > maximo) {
            throw new IllegalArgumentException(nombre + " no puede superar " + maximo + " caracteres");
        }
    }

    private static String truncar(String motivo) {
        if (motivo == null || motivo.length() <= MAX_MOTIVO) {
            return motivo;
        }
        return motivo.substring(0, MAX_MOTIVO);
    }
}
