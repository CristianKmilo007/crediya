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
        @DefaultValue("https://sandbox-api.openpay.co") String urlBase,
        @DefaultValue("example.com") String dominioCorreoClientes,
        @DefaultValue("5s") Duration tiempoConexion,
        @DefaultValue("20s") Duration tiempoLectura) {

    /** Representación sin la llave privada: solo indica si está configurada. */
    @Override
    public String toString() {
        return "OpenpayProperties[merchantId=" + merchantId
                + ", privateKey=" + (privateKey == null || privateKey.isBlank() ? "<vacía>" : "<oculta>")
                + ", urlBase=" + urlBase
                + ", dominioCorreoClientes=" + dominioCorreoClientes
                + ", tiempoConexion=" + tiempoConexion
                + ", tiempoLectura=" + tiempoLectura + "]";
    }
}
