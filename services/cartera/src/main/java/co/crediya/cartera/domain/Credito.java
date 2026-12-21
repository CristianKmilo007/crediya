package co.crediya.cartera.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Agregado raíz del dominio: un crédito desembolsado, con su calendario de {@link Cuota}s y su historial de
 * {@link Movimiento}s.
 *
 * <p>Un agregado es el grupo de objetos que se guarda y se modifica como una unidad y que protege
 * sus propias reglas: nadie cambia el estado desde fuera, solo a través de {@link #desembolsar} y
 * {@link #aplicarPago}, que validan antes de cambiar. No hay setters.
 *
 * <p>Cada operación registra un evento de dominio ({@link CreditoDesembolsado} o {@link PagoAplicado}) y un
 * {@link Movimiento}. El caso de uso los recoge con {@link #extraerEventos()} y {@link #extraerMovimientosNuevos()}
 * y los entrega a los puertos. El dominio no publica ni guarda nada por sí mismo.
 *
 * <p><b>Sobre los movimientos:</b> el agregado solo conserva los movimientos generados en la operación en curso,
 * no todo el historial. Un crédito a 60 meses acumula 61 movimientos y cargarlos todos para cada pago sería un
 * desperdicio; el historial se consulta aparte, con paginación (puerto de consulta de movimientos).
 *
 * <p>Los métodos reciben el {@link Instant} actual en lugar de leer el reloj del sistema, para que
 * las pruebas sean deterministas (el caso de uso lo obtiene de un {@link java.time.Clock} inyectado).
 */
public final class Credito {

    /**
     * Zona horaria de negocio del banco. El calendario de vencimientos se calcula con la fecha de Colombia: un
     * desembolso a las 22:00 del 31 de enero en Bogotá es, en UTC, la 03:00 del 1 de febrero. Con la fecha UTC
     * las cuotas vencerían un día más tarde de lo que el cliente espera. Los instantes se guardan y se
     * exponen siempre en UTC; esta zona solo decide qué día del calendario es "hoy".
     */
    public static final ZoneId ZONA_NEGOCIO = ZoneId.of("America/Bogota");

    /** Plazo mínimo que cartera acepta al desembolsar. */
    public static final int PLAZO_MINIMO_MESES = 1;

    /**
     * Plazo máximo que cartera acepta al desembolsar: 360 meses (30 años).
     *
     * <p>Es una defensa del propio dominio de cartera, no la regla del producto. La política comercial (hoy, de 6 a 60
     * meses) le pertenece al servicio de solicitudes, que es quien la valida y puede cambiarla. Por eso este límite es
     * deliberadamente más amplio: cartera solo protege su invariante de que un calendario es finito y razonable.
     * El calendario crea una cuota por mes, así que un evento corrupto con un plazo gigante (por ejemplo 100000)
     * agotaría la memoria antes de poder enviarse a la cola de mensajes muertos. Y si el producto cambia (digamos, a
     * 84 meses), cartera sigue aceptando los créditos sin necesidad de desplegarse de nuevo.
     */
    public static final int PLAZO_MAXIMO_MESES = 360;

    private final CreditoId id;
    private final SolicitudId solicitudId;
    private final ClienteId clienteId;
    private final Dinero monto;
    private final int plazoMeses;
    private final TasaInteres tasa;
    private final Dinero cuotaMensual;
    private final Instant desembolsadoEn;
    private final List<Cuota> cuotas;

    private EstadoCredito estado;
    private final List<Movimiento> movimientosNuevos = new ArrayList<>();
    private final List<EventoCredito> eventos = new ArrayList<>();

    private Credito(CreditoId id, SolicitudId solicitudId, ClienteId clienteId, Dinero monto, int plazoMeses,
                    TasaInteres tasa, Dinero cuotaMensual, Instant desembolsadoEn, EstadoCredito estado,
                    List<Cuota> cuotas) {
        this.id = id;
        this.solicitudId = solicitudId;
        this.clienteId = clienteId;
        this.monto = monto;
        this.plazoMeses = plazoMeses;
        this.tasa = tasa;
        this.cuotaMensual = cuotaMensual;
        this.desembolsadoEn = desembolsadoEn;
        this.estado = estado;
        this.cuotas = cuotas;
    }

    /**
     * Desembolsa un crédito a partir de los datos de una solicitud aprobada.
     *
     * <p>Construye el calendario con la {@code cuotaMensual} recibida (el valor que el cliente aceptó, no uno
     * recalculado), registra el movimiento DESEMBOLSO y el evento {@link CreditoDesembolsado}.
     *
     * @throws IllegalArgumentException si el plazo no está entre {@link #PLAZO_MINIMO_MESES} y
     *         {@link #PLAZO_MAXIMO_MESES}, o si el monto o la cuota son cero. Es el tipo de excepción que el oyente
     *         deja salir para que el mensaje se reintente y termine en la cola de mensajes muertos.
     */
    public static Credito desembolsar(CreditoId id, SolicitudId solicitudId, ClienteId clienteId, Dinero monto,
                                      int plazoMeses, TasaInteres tasa, Dinero cuotaMensual, Instant ahora) {
        if (plazoMeses < PLAZO_MINIMO_MESES || plazoMeses > PLAZO_MAXIMO_MESES) {
            throw new IllegalArgumentException("El plazo debe estar entre " + PLAZO_MINIMO_MESES + " y "
                    + PLAZO_MAXIMO_MESES + " meses: " + plazoMeses);
        }
        if (monto.esCero() || cuotaMensual.esCero()) {
            throw new IllegalArgumentException("El monto y la cuota mensual deben ser mayores que cero");
        }
        List<Cuota> calendario = CalendarioFrances.construir(monto, plazoMeses, tasa, cuotaMensual,
                ahora.atZone(ZONA_NEGOCIO).toLocalDate());
        Credito credito = new Credito(id, solicitudId, clienteId, monto, plazoMeses, tasa, cuotaMensual, ahora,
                EstadoCredito.VIGENTE, new ArrayList<>(calendario));
        credito.movimientosNuevos.add(Movimiento.desembolso(monto, ahora));
        credito.eventos.add(new CreditoDesembolsado(id, solicitudId, clienteId, monto, ahora));
        return credito;
    }

    /**
     * Reconstruye un crédito ya guardado. Solo lo usa el adaptador de persistencia: no valida reglas de
     * negocio ni registra eventos, porque el hecho ya ocurrió cuando se guardó.
     */
    public static Credito reconstituir(CreditoId id, SolicitudId solicitudId, ClienteId clienteId, Dinero monto,
                                       int plazoMeses, TasaInteres tasa, Dinero cuotaMensual, Instant desembolsadoEn,
                                       EstadoCredito estado, List<Cuota> cuotas) {
        List<Cuota> ordenadas = new ArrayList<>(cuotas);
        ordenadas.sort(Comparator.comparingInt(Cuota::numero));
        return new Credito(id, solicitudId, clienteId, monto, plazoMeses, tasa, cuotaMensual, desembolsadoEn,
                estado, ordenadas);
    }

    /**
     * Comprueba, sin cambiar nada, que la cuota {@code numeroCuota} se puede pagar ahora, y la devuelve. Reglas, en
     * este orden:
     * <ol>
     *   <li>La cuota debe existir (404 CUOTA_NO_ENCONTRADA).</li>
     *   <li>El crédito no puede estar ya PAGADO (409 ESTADO_INVALIDO).</li>
     *   <li>La cuota no puede estar ya pagada (409 CUOTA_YA_PAGADA).</li>
     *   <li>Debe ser la siguiente cuota pendiente: las cuotas se pagan en orden (422 CUOTA_FUERA_DE_ORDEN).</li>
     * </ol>
     * Lo usa {@link #aplicarPago} y también el pago en línea, que debe rechazar una cuota inválida antes de crear un
     * cobro en la pasarela.
     */
    public Cuota validarPago(int numeroCuota) {
        Cuota cuota = cuotas.stream().filter(c -> c.numero() == numeroCuota).findFirst()
                .orElseThrow(() -> RecursoNoEncontradoException.cuota(numeroCuota));
        if (estado == EstadoCredito.PAGADO) {
            throw new ConflictoDeEstadoException(CodigoError.ESTADO_INVALIDO, "El crédito ya está pagado por completo");
        }
        if (cuota.estaPagada()) {
            throw new ConflictoDeEstadoException(CodigoError.CUOTA_YA_PAGADA,
                    "La cuota " + numeroCuota + " ya fue pagada");
        }
        // Como el crédito no está PAGADO y la cuota está pendiente, siempre existe una próxima cuota.
        Cuota siguiente = proximaCuota().orElseThrow();
        if (siguiente.numero() != numeroCuota) {
            throw new ReglaDeNegocioException(CodigoError.CUOTA_FUERA_DE_ORDEN,
                    "Las cuotas se pagan en orden: primero debe pagar la cuota " + siguiente.numero());
        }
        return cuota;
    }

    /**
     * Paga la cuota {@code numeroCuota} completa. Primero aplica las reglas de {@link #validarPago(int)}; si todas se
     * cumplen, baja el saldo, registra el movimiento PAGO y el evento {@link PagoAplicado}; cuando se paga la última
     * cuota el crédito pasa a PAGADO.
     */
    public void aplicarPago(int numeroCuota, Instant ahora) {
        Cuota cuota = validarPago(numeroCuota);
        cuota.marcarPagada(ahora);
        Dinero saldo = saldoPendiente();
        if (cuotas.stream().allMatch(Cuota::estaPagada)) {
            estado = EstadoCredito.PAGADO;
        }
        movimientosNuevos.add(Movimiento.pago(cuota, saldo, ahora));
        eventos.add(new PagoAplicado(id, clienteId, numeroCuota, cuota.valor(), saldo, ahora));
    }

    /** Saldo pendiente = suma del capital de las cuotas aún no pagadas. Termina en exactamente 0,00. */
    public Dinero saldoPendiente() {
        return cuotas.stream().filter(c -> !c.estaPagada()).map(Cuota::capital).reduce(Dinero.CERO, Dinero::sumar);
    }

    /** La cuota pendiente de menor número, o vacío si el crédito está pagado. */
    public Optional<Cuota> proximaCuota() {
        return cuotas.stream().filter(c -> !c.estaPagada()).findFirst();
    }

    public int cuotasPagadas() {
        return (int) cuotas.stream().filter(Cuota::estaPagada).count();
    }

    /** Entrega los eventos registrados desde la última vez y los olvida, para no publicarlos dos veces. */
    public List<EventoCredito> extraerEventos() {
        List<EventoCredito> copia = List.copyOf(eventos);
        eventos.clear();
        return copia;
    }

    /** Entrega los movimientos nuevos (para guardarlos) y los olvida. */
    public List<Movimiento> extraerMovimientosNuevos() {
        List<Movimiento> copia = List.copyOf(movimientosNuevos);
        movimientosNuevos.clear();
        return copia;
    }

    public CreditoId id() {
        return id;
    }

    public SolicitudId solicitudId() {
        return solicitudId;
    }

    public ClienteId clienteId() {
        return clienteId;
    }

    public Dinero monto() {
        return monto;
    }

    public int plazoMeses() {
        return plazoMeses;
    }

    public TasaInteres tasa() {
        return tasa;
    }

    public Dinero cuotaMensual() {
        return cuotaMensual;
    }

    public Instant desembolsadoEn() {
        return desembolsadoEn;
    }

    public EstadoCredito estado() {
        return estado;
    }

    /** Calendario completo, ordenado por número de cuota. La lista no se puede modificar desde fuera. */
    public List<Cuota> cuotas() {
        return Collections.unmodifiableList(cuotas);
    }
}
