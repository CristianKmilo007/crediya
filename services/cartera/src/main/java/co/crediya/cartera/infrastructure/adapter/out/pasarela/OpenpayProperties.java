package co.crediya.cartera.infrastructure.adapter.out.pasarela;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración tipada de Openpay (prefijo {@code crediya.pagos.openpay} en application.yml).
 *
 * <p>No lleva {@code @NotBlank}: debe poder enlazarse también en modo {@code simulada}, donde no hay llaves. La
 * validación ocurre al crear {@link OpenpayPasarelaAdapter}, es decir, solo cuando el modo es {@code openpay}.
 *
 * <p>{@link #toString()} nunca imprime la llave privada, para que no llegue por accidente a un registro ni a un
 * mensaje de error.
 *
 * @param merchantId            identificador del comercio en Openpay
 * @param privateKey            llave privada ({@code sk_...}); es el secreto con el que cartera se autentica
 * @param llavePublica          llave pública ({@code pk_...}), opcional: es la que el navegador usa con Openpay.js para
 *                              convertir una tarjeta en un token. Sin ella no se pueden guardar tarjetas. No es un
 *                              secreto, pero nunca debe ser la llave privada: si empieza por {@code sk_} o es igual a
 *                              ella, o no empieza por {@code pk_}, el servicio no arranca
 * @param urlBase               dirección de la API; la del sandbox por defecto, y debe ser HTTPS
 * @param dominioCorreoClientes dominio con el que se arma el correo del cliente ({@code <cliente>@<dominio>}); Openpay
 *                              exige un correo y el token del cliente no lo trae. El valor por defecto,
 *                              {@code example.com}, está reservado por la RFC 2606 y nunca recibe correo real
 * @param tiempoConexion        tiempo máximo para establecer la conexión
 * @param tiempoLectura         tiempo máximo de espera de la respuesta
 */
@ConfigurationProperties(prefix = "crediya.pagos.openpay")
public record OpenpayProperties(
        String merchantId,
        String privateKey,
        String llavePublica,
        @DefaultValue("https://sandbox-api.openpay.co") String urlBase,
        @DefaultValue("example.com") String dominioCorreoClientes,
        @DefaultValue("5s") Duration tiempoConexion,
        @DefaultValue("20s") Duration tiempoLectura) {

    /**
     * Rechaza al arrancar una llave pública que en realidad sea la privada: esa llave viajaría al navegador. Los
     * mensajes nombran la variable de entorno y nunca incluyen el valor de ninguna llave.
     */
    public OpenpayProperties {
        if (llavePublica != null && !llavePublica.isBlank()) {
            if (llavePublica.startsWith("sk_") || llavePublica.equals(privateKey)) {
                throw new IllegalArgumentException("OPENPAY_PUBLIC_KEY debe ser la llave pública (pk_), nunca la "
                        + "privada (sk_): la llave pública se entrega al navegador");
            }
            if (!llavePublica.startsWith("pk_")) {
                throw new IllegalArgumentException("OPENPAY_PUBLIC_KEY debe ser la llave pública, que empieza por pk_");
            }
        }
    }

    /** Si hay una llave pública configurada; sin ella no se pueden guardar tarjetas. */
    public boolean tieneLlavePublica() {
        return llavePublica != null && !llavePublica.isBlank();
    }

    /**
     * Si la API es la del sandbox de Openpay: el nombre del servidor de {@link #urlBase} empieza por {@code sandbox-}.
     * Openpay.js necesita saberlo para hablar con el sandbox (por ejemplo, {@code OpenPay.setSandboxMode(true)}).
     */
    public boolean esSandbox() {
        try {
            String servidor = java.net.URI.create(urlBase).getHost();
            return servidor != null && servidor.toLowerCase(java.util.Locale.ROOT).startsWith("sandbox-");
        } catch (IllegalArgumentException | NullPointerException e) {
            return false;
        }
    }

    /** Representación sin la llave privada: solo indica si está configurada. */
    @Override
    public String toString() {
        return "OpenpayProperties[merchantId=" + merchantId
                + ", privateKey=" + (privateKey == null || privateKey.isBlank() ? "<vacía>" : "<oculta>")
                + ", llavePublica=" + (tieneLlavePublica() ? "<configurada>" : "<vacía>")
                + ", urlBase=" + urlBase
                + ", dominioCorreoClientes=" + dominioCorreoClientes
                + ", tiempoConexion=" + tiempoConexion
                + ", tiempoLectura=" + tiempoLectura + "]";
    }
}
