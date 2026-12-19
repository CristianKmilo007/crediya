package co.crediya.solicitudes.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Agregado raíz del dominio: una solicitud de crédito de un cliente.
 *
 * <p>Un agregado es el grupo de objetos que se guarda y se modifica como una unidad y que protege
 * sus propias reglas: nadie cambia el estado desde fuera, solo a través de {@link #aprobar} y
 * {@link #rechazar}, que validan antes de cambiar. No hay setters.
 *
 * <p>Cada transición registra un evento de dominio ({@link SolicitudAprobada} o
 * {@link SolicitudRechazada}). El caso de uso los recoge con {@link #extraerEventos()} y los entrega
 * al puerto de publicación. El dominio no publica nada por sí mismo: solo dice qué pasó.
 *
 * <p>Los métodos reciben el {@link Instant} actual en lugar de leer el reloj del sistema, para que
 * las pruebas sean deterministas (el caso de uso lo obtiene de un {@link java.time.Clock} inyectado).
 */
public final class Solicitud {

    private final SolicitudId id;
    private final ClienteId clienteId;
    private final Dinero monto;
    private final PlazoMeses plazo;
    private final Dinero ingresosMensuales;
    private final TasaInteres tasa;
    private final Dinero cuotaMensual;
    private final Instant creadaEn;

    private EstadoSolicitud estado;
    private String motivoRechazo;
    private Instant resueltaEn;
    private final List<EventoSolicitud> eventos = new ArrayList<>();

    private Solicitud(SolicitudId id, ClienteId clienteId, Dinero monto, PlazoMeses plazo,
                      Dinero ingresosMensuales, TasaInteres tasa, Dinero cuotaMensual, Instant creadaEn,
                      EstadoSolicitud estado, String motivoRechazo, Instant resueltaEn) {
        this.id = id;
        this.clienteId = clienteId;
        this.monto = monto;
        this.plazo = plazo;
        this.ingresosMensuales = ingresosMensuales;
        this.tasa = tasa;
        this.cuotaMensual = cuotaMensual;
        this.creadaEn = creadaEn;
        this.estado = estado;
        this.motivoRechazo = motivoRechazo;
        this.resueltaEn = resueltaEn;
    }

    /**
     * Radica (crea) una solicitud nueva en estado PENDIENTE.
     *
     * <p>Valida monto y plazo contra la política (422 si fallan) y fija la cuota con la tasa vigente
     * en este momento: la tasa y la cuota quedan "congeladas" en la solicitud, aunque la tasa cambie después.
     */
    public static Solicitud radicar(SolicitudId id, ClienteId clienteId, Dinero monto, PlazoMeses plazo,
                                    Dinero ingresosMensuales, TasaInteres tasaVigente, Instant ahora) {
        if (ingresosMensuales.esCero()) {
            throw new IllegalArgumentException("Los ingresos mensuales deben ser mayores que cero");
        }
        PoliticaCredito.validarMontoYPlazo(monto, plazo);
        Dinero cuota = CalculadoraCuota.calcular(monto, tasaVigente, plazo);
        return new Solicitud(id, clienteId, monto, plazo, ingresosMensuales, tasaVigente, cuota, ahora,
                EstadoSolicitud.PENDIENTE, null, null);
    }

    /**
     * Reconstruye una solicitud ya guardada. Solo lo usa el adaptador de persistencia: no valida
     * reglas de negocio ni registra eventos, porque el hecho ya ocurrió cuando se guardó.
     */
    public static Solicitud reconstituir(SolicitudId id, ClienteId clienteId, Dinero monto, PlazoMeses plazo,
                                         Dinero ingresosMensuales, TasaInteres tasa, Dinero cuotaMensual,
                                         Instant creadaEn, EstadoSolicitud estado, String motivoRechazo,
                                         Instant resueltaEn) {
        return new Solicitud(id, clienteId, monto, plazo, ingresosMensuales, tasa, cuotaMensual, creadaEn,
                estado, motivoRechazo, resueltaEn);
    }

    /**
     * Aprueba la solicitud. Solo es posible desde PENDIENTE (409 si no) y solo si la cuota no supera
     * el 30 % de los ingresos mensuales (422 si la supera).
     */
    public void aprobar(Instant ahora) {
        exigirPendiente("aprobar");
        if (!PoliticaCredito.cuotaEsPagable(cuotaMensual, ingresosMensuales)) {
            throw new ReglaDeNegocioException(CodigoError.CAPACIDAD_DE_PAGO_INSUFICIENTE,
                    "La cuota mensual supera el 30 % de los ingresos mensuales del cliente");
        }
        this.estado = EstadoSolicitud.APROBADA;
        this.resueltaEn = ahora;
        eventos.add(new SolicitudAprobada(id, clienteId, monto, plazo, tasa, cuotaMensual, ahora));
    }

    /** Rechaza la solicitud con un motivo obligatorio. Solo es posible desde PENDIENTE (409 si no). */
    public void rechazar(String motivo, Instant ahora) {
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("El motivo del rechazo es obligatorio");
        }
        exigirPendiente("rechazar");
        this.estado = EstadoSolicitud.RECHAZADA;
        this.motivoRechazo = motivo.strip();
        this.resueltaEn = ahora;
        eventos.add(new SolicitudRechazada(id, clienteId, this.motivoRechazo, ahora));
    }

    /** Entrega los eventos registrados desde la última vez y los olvida, para no publicarlos dos veces. */
    public List<EventoSolicitud> extraerEventos() {
        List<EventoSolicitud> copia = List.copyOf(eventos);
        eventos.clear();
        return copia;
    }

    private void exigirPendiente(String accion) {
        if (estado != EstadoSolicitud.PENDIENTE) {
            throw new ConflictoDeEstadoException(CodigoError.ESTADO_INVALIDO,
                    "No se puede " + accion + " una solicitud en estado " + estado);
        }
    }

    // Los getters solo exponen datos: el estado cambia únicamente a través de aprobar() y rechazar().

    /** Identificador único de la solicitud. */
    public SolicitudId id() {
        return id;
    }

    /** Cliente que radicó la solicitud (solo él puede verla en "mis solicitudes"). */
    public ClienteId clienteId() {
        return clienteId;
    }

    /** Monto solicitado, en pesos. */
    public Dinero monto() {
        return monto;
    }

    /** Plazo solicitado, en meses. */
    public PlazoMeses plazo() {
        return plazo;
    }

    /** Ingresos mensuales declarados por el cliente; con ellos se valida la capacidad de pago al aprobar. */
    public Dinero ingresosMensuales() {
        return ingresosMensuales;
    }

    /** Tasa vigente cuando se radicó; queda congelada aunque la tasa cambie después. */
    public TasaInteres tasa() {
        return tasa;
    }

    /** Cuota mensual calculada al radicar con la tasa congelada. */
    public Dinero cuotaMensual() {
        return cuotaMensual;
    }

    /** Instante (UTC) en que se radicó la solicitud. */
    public Instant creadaEn() {
        return creadaEn;
    }

    /** Estado actual: PENDIENTE, APROBADA o RECHAZADA. */
    public EstadoSolicitud estado() {
        return estado;
    }

    /** Motivo del rechazo; es nulo mientras la solicitud no esté RECHAZADA. */
    public String motivoRechazo() {
        return motivoRechazo;
    }

    /** Momento de la aprobación o del rechazo; es nulo mientras esté PENDIENTE. */
    public Instant resueltaEn() {
        return resueltaEn;
    }
}
