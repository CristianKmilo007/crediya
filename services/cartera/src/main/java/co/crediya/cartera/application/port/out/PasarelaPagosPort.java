package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPagoId;
import java.time.Instant;

/**
 * Puerto de salida: la pasarela de pagos en línea (por ejemplo Openpay). La aplicación define qué necesita de ella;
 * la infraestructura decide cómo se habla con el proveedor (aquí, una API HTTP).
 *
 * <p>Hay tres operaciones, y ninguna aplica el pago a la cuota: crear la página de pago, donde el cliente elige cómo
 * pagar (tarjeta, PSE o efectivo en un punto de pago) y paga; consultar cómo va el pago de un intento, y cerrar una
 * página de pago que ya no se quiere usar. Quien confirma el pago es la aplicación, después de consultar la pasarela
 * directamente y nunca a partir de lo que informe el navegador del cliente.
 *
 * <p>Las tres operaciones lanzan {@link PasarelaNoDisponibleException} cuando la pasarela no responde o responde con
 * un error; el detalle técnico queda en el registro del servidor y no viaja al cliente.
 */
public interface PasarelaPagosPort {

    /** Nombre corto de la pasarela (por ejemplo {@code openpay}); se guarda en cada intento de pago. */
    String nombre();

    /**
     * Crea la página de pago alojada por la pasarela: devuelve la URL a la que se envía al cliente, que allí elige el
     * medio de pago. La pasarela no crea ningún cobro hasta que el cliente paga.
     *
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible o rechaza la solicitud
     */
    CobroCreado crearCobro(SolicitudCobro solicitud);

    /**
     * Consulta cómo va el pago de un intento. La pasarela puede tener ningún cobro (el cliente aún no pagó), uno o
     * varios (el cliente reintentó en la misma página); el resultado resume todos ellos. Funciona también con los
     * intentos creados antes de existir la página de pago, porque su referencia es la misma.
     *
     * @param referencia identificador del intento, tal como se envió en {@link SolicitudCobro#referencia()}
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible o su respuesta no se entiende
     */
    ResultadoCobro consultarCobro(IntentoPagoId referencia);

    /**
     * Cierra una página de pago para que ya no se pueda pagar en ella.
     *
     * <p>Después de llamar a esta operación, quien llama tiene que volver a consultar los cobros
     * ({@link #consultarCobro}): un pago pudo entrar justo antes del cierre.
     *
     * @param transaccionId identificador de la página de pago, tal como lo devolvió {@link #crearCobro}
     * @return {@code true} si la página ya no se puede pagar (se cerró ahora o ya estaba cerrada); {@code false} si la
     *         pasarela no permite cerrarla (por ejemplo, porque se acaba de pagar, o porque ese identificador no es de
     *         una página)
     * @throws PasarelaNoDisponibleException ante cualquier otro fallo
     */
    boolean cerrarPagina(String transaccionId);

    /**
     * Datos necesarios para crear la página de pago.
     *
     * @param referencia   identificador del intento de pago; viaja a la pasarela como referencia del pago
     * @param valor        valor total a cobrar, con dos decimales
     * @param descripcion  texto que verá el cliente en la página de pago
     * @param pagador      quién paga
     * @param urlRetorno   URL a la que la pasarela devuelve al cliente tras pagar
     * @param cierraPagina instante en que la página de pago deja de aceptar pagos; la pasarela la cierra a esa hora
     *                     (con precisión de minutos, sin pasarse de ella). Es también el plazo que la página muestra
     *                     para pagar en efectivo en un punto de pago
     */
    record SolicitudCobro(IntentoPagoId referencia, Dinero valor, String descripcion, Pagador pagador,
                          String urlRetorno, Instant cierraPagina) {
    }

    /**
     * Quién paga. La pasarela exige un nombre y un correo; como el token del cliente no trae correo, el adaptador
     * deriva uno a partir del identificador del cliente.
     *
     * @param clienteId identificador del cliente en CrediYa
     * @param nombre    nombre completo del cliente (puede venir vacío; el adaptador usa un nombre genérico)
     */
    record Pagador(ClienteId clienteId, String nombre) {
    }

    /**
     * Página de pago recién creada.
     *
     * @param transaccionId identificador de la página de pago en la pasarela
     * @param urlPago       URL de la página de pago alojada por la pasarela
     */
    record CobroCreado(String transaccionId, String urlPago) {
    }

    /**
     * Cómo va el pago de un intento según la pasarela.
     *
     * @param estado         estado normalizado del pago
     * @param motivo         explicación: en RECHAZADO, la razón del rechazo; en PENDIENTE, la razón del último intento
     *                       fallido, si lo hubo; es nulo en los demás casos
     * @param plazoEfectivo  solo en EN_PROCESO por un pago en efectivo: hasta cuándo se puede pagar en el punto de
     *                       pago; es nulo si no aplica o si la pasarela no informó una fecha válida
     */
    record ResultadoCobro(EstadoCobro estado, String motivo, Instant plazoEfectivo) {

        /** Resultado sin plazo de pago en efectivo, que es el caso de casi todos los estados. */
        public ResultadoCobro(EstadoCobro estado, String motivo) {
            this(estado, motivo, null);
        }
    }

    /** Estado del pago de un intento, ya traducido del vocabulario propio de cada pasarela. */
    enum EstadoCobro {
        /** El cliente todavía no pagó (o sus intentos fallaron): puede pagar en la misma página de pago. */
        PENDIENTE,
        /** Hay un pago en marcha que aún no termina (el banco confirma, o el efectivo espera en un punto de pago). */
        EN_PROCESO,
        /** El pago se completó: el dinero fue cobrado. */
        APROBADO,
        /** El pago no se completará (revertido). */
        RECHAZADO
    }
}
