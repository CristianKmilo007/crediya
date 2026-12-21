package co.crediya.cartera.infrastructure.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración tipada de los pagos de cuotas (prefijo {@code crediya.pagos} en application.yml).
 *
 * <p>La variable {@code PAGOS_PASARELA} decide cómo se paga una cuota. Solo uno de los dos caminos está activo a la
 * vez: el otro responde 409 para que el cliente nunca pague por un camino que no corresponde.
 *
 * @param pasarela   modo de pago: {@link TipoPasarela#SIMULADA} (por defecto) o {@link TipoPasarela#OPENPAY}
 * @param urlRetorno dirección pública del sitio, sin barra final; el cliente regresa a
 *                   {@code <urlRetorno>/creditos/pagos/<intento>} después de pagar en la pasarela. Se arma en el
 *                   servidor y nunca a partir de la petición, para que nadie pueda usarla como redirección abierta
 * @param esperaIntentoSinCobro tiempo que debe pasar desde que se creó un intento pendiente que todavía no tiene cobro
 *                   para que otra petición pueda darlo por abandonado y reemplazarlo. Mientras no pase, ese intento
 *                   puede estar esperando la respuesta de la pasarela, así que no se toca. Debe ser mayor que la suma
 *                   de los tiempos de conexión y de lectura de la pasarela (por defecto 5 s + 20 s) y mayor que cero
 * @param vigenciaIntento cuánto puede esperar un intento pendiente con cobro a que el cliente pague. Pasado ese
 *                   tiempo, si la pasarela todavía lo reporta pendiente, el intento se cierra como RECHAZADO (vencido)
 *                   y el cliente puede empezar un pago nuevo. Por defecto 60 minutos; debe ser mayor que cero
 * @param vigenciaPagoEfectivo plazo, contado desde que se crea el intento, para pagar en efectivo en un punto de pago
 *                   (es el {@code due_date} del cobro en efectivo de Openpay). Por defecto 24 horas; debe ser mayor que
 *                   cero. La ventana del reconciliador debe superarlo por al menos una hora
 * @param reconciliacion ajustes del reconciliador programado, que confirma los pagos a los que el cliente no volvió
 */
@ConfigurationProperties(prefix = "crediya.pagos")
public record PagosProperties(
        @DefaultValue("simulada") TipoPasarela pasarela,
        @DefaultValue("http://localhost:8080") String urlRetorno,
        @DefaultValue("60s") Duration esperaIntentoSinCobro,
        @DefaultValue("60m") Duration vigenciaIntento,
        @DefaultValue("24h") Duration vigenciaPagoEfectivo,
        @DefaultValue Reconciliacion reconciliacion) {

    /**
     * Rechaza al arrancar cualquier valor inútil: el servicio no debe iniciar con una configuración que no funciona. Cada
     * mensaje nombra el ajuste (y su variable de entorno, si tiene).
     */
    public PagosProperties {
        positiva(esperaIntentoSinCobro, "crediya.pagos.espera-intento-sin-cobro (PAGOS_ESPERA_INTENTO_SIN_COBRO)",
                "60s");
        positiva(vigenciaIntento, "crediya.pagos.vigencia-intento (PAGOS_VIGENCIA_INTENTO)", "60m");
        positiva(vigenciaPagoEfectivo, "crediya.pagos.vigencia-pago-efectivo (PAGOS_VIGENCIA_PAGO_EFECTIVO)", "24h");
        if (reconciliacion == null) {
            throw new IllegalArgumentException("crediya.pagos.reconciliacion es obligatorio");
        }
        // Los intentos vencidos deben seguir dentro de la ventana, o el reconciliador nunca llegaría a cerrarlos.
        if (reconciliacion.ventana().compareTo(vigenciaIntento) <= 0) {
            throw new IllegalArgumentException("crediya.pagos.reconciliacion.ventana debe ser mayor que "
                    + "crediya.pagos.vigencia-intento (PAGOS_VIGENCIA_INTENTO), para que los intentos vencidos "
                    + "todavía entren en la ventana");
        }
        // Un pago en efectivo puede completarse hasta su plazo; el reconciliador debe seguir mirándolo un rato después.
        if (reconciliacion.ventana().compareTo(vigenciaPagoEfectivo.plus(MARGEN_VENTANA)) < 0) {
            throw new IllegalArgumentException("crediya.pagos.reconciliacion.ventana debe superar por al menos 1 hora a "
                    + "crediya.pagos.vigencia-pago-efectivo (PAGOS_VIGENCIA_PAGO_EFECTIVO), para que los pagos en "
                    + "efectivo hechos hasta su plazo todavía entren en la ventana");
        }
    }

    /** Margen mínimo entre el plazo de pago en efectivo y el fin de la ventana del reconciliador. */
    static final Duration MARGEN_VENTANA = Duration.ofHours(1);

    /**
     * Ajustes del reconciliador: una tarea programada que, solo con el modo {@code openpay}, consulta a la pasarela los
     * intentos pendientes y aplica los pagos a los que el cliente no volvió.
     *
     * @param habilitada si el reconciliador corre; se apaga en las pruebas para que sean deterministas
     * @param intervalo  tiempo entre el fin de una pasada y el inicio de la siguiente; por defecto 60 s
     * @param edadMinima edad mínima de un intento para revisarlo, para dar tiempo a que el cliente vuelva solo; por
     *                   defecto 2 min
     * @param ventana    edad máxima de un intento para revisarlo; por defecto 48 h. Debe ser mayor que la vigencia del intento y superar por al menos 1 h el plazo de pago en
     *                   efectivo
     * @param lote       máximo de intentos por pasada; por defecto 20
     */
    public record Reconciliacion(
            @DefaultValue("true") boolean habilitada,
            @DefaultValue("60s") Duration intervalo,
            @DefaultValue("2m") Duration edadMinima,
            @DefaultValue("48h") Duration ventana,
            @DefaultValue("20") int lote) {

        /** Rechaza al arrancar duraciones nulas, cero o negativas y un lote que no sea positivo. */
        public Reconciliacion {
            positiva(intervalo, "crediya.pagos.reconciliacion.intervalo (PAGOS_RECONCILIACION_INTERVALO)", "60s");
            positiva(edadMinima, "crediya.pagos.reconciliacion.edad-minima", "2m");
            positiva(ventana, "crediya.pagos.reconciliacion.ventana", "48h");
            if (lote <= 0) {
                throw new IllegalArgumentException("crediya.pagos.reconciliacion.lote debe ser un número mayor que "
                        + "cero, por ejemplo 20");
            }
        }
    }

    /** Falla con un mensaje que nombra el ajuste si la duración es nula, cero o negativa. */
    private static void positiva(Duration valor, String ajuste, String ejemplo) {
        if (valor == null || valor.isZero() || valor.isNegative()) {
            throw new IllegalArgumentException(ajuste + " debe ser una duración mayor que cero, por ejemplo " + ejemplo);
        }
    }

    /** Modos de pago disponibles. */
    public enum TipoPasarela {
        /** El cliente confirma un cuadro de diálogo y la cuota se marca pagada, sin pasarela (modo de demostración). */
        SIMULADA,
        /** El cliente paga en la página de Openpay (tarjeta, PSE o efectivo) y cartera confirma el pago con Openpay. */
        OPENPAY;

        /** El nombre en minúsculas que ve el frontend, por ejemplo {@code openpay}. */
        public String nombre() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }
}
