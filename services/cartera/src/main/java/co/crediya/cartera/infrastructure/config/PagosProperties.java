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
 */
@ConfigurationProperties(prefix = "crediya.pagos")
public record PagosProperties(
        @DefaultValue("simulada") TipoPasarela pasarela,
        @DefaultValue("http://localhost:8080") String urlRetorno,
        @DefaultValue("60s") Duration esperaIntentoSinCobro) {

    /** Rechaza al arrancar una espera nula, cero o negativa: el servicio no debe iniciar con una configuración inútil. */
    public PagosProperties {
        if (esperaIntentoSinCobro == null || esperaIntentoSinCobro.isZero() || esperaIntentoSinCobro.isNegative()) {
            throw new IllegalArgumentException("crediya.pagos.espera-intento-sin-cobro (PAGOS_ESPERA_INTENTO_SIN_COBRO) "
                    + "debe ser una duración mayor que cero, por ejemplo 60s");
        }
    }

    /** Modos de pago disponibles. */
    public enum TipoPasarela {
        /** El cliente confirma un cuadro de diálogo y la cuota se marca pagada, sin pasarela (modo de demostración). */
        SIMULADA,
        /** El cliente paga con tarjeta en el formulario de Openpay y cartera confirma el cobro con Openpay. */
        OPENPAY;

        /** El nombre en minúsculas que ve el frontend, por ejemplo {@code openpay}. */
        public String nombre() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }
}
