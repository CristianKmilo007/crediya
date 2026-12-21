package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPagoId;

/**
 * Puerto de salida: la pasarela de pagos en línea (por ejemplo Openpay). La aplicación define qué necesita de ella;
 * la infraestructura decide cómo se habla con el proveedor (aquí, una API HTTP).
 *
 * <p>Solo hay dos operaciones, y ninguna aplica el pago a la cuota: crear un cobro con redirección (el cliente paga
 * en el formulario alojado por la pasarela) y consultar el estado de un cobro ya creado. Quien confirma el pago es
 * la aplicación, después de consultar el cobro directamente a la pasarela y nunca a partir de lo que informe el
 * navegador del cliente.
 *
 * <p>Ambas operaciones lanzan {@link PasarelaNoDisponibleException} cuando la pasarela no responde o responde con
 * un error; el detalle técnico queda en el registro del servidor y no viaja al cliente.
 */
public interface PasarelaPagosPort {

    /** Nombre corto de la pasarela (por ejemplo {@code openpay}); se guarda en cada intento de pago. */
    String nombre();

    /**
     * Crea un cobro con tarjeta y redirección: la pasarela devuelve la URL de su formulario de pago, a la que se
     * envía al cliente.
     *
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible o rechaza la solicitud
     */
    CobroCreado crearCobro(SolicitudCobro solicitud);

    /**
     * Consulta el estado actual de un cobro ya creado.
     *
     * @param transaccionId identificador del cobro en la pasarela, tal como lo devolvió {@link #crearCobro}
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible o no conoce el cobro
     */
    ResultadoCobro consultarCobro(String transaccionId);

    /**
     * Datos necesarios para crear un cobro.
     *
     * @param referencia  identificador del intento de pago; viaja a la pasarela como referencia del cobro
     * @param valor       valor total a cobrar, con dos decimales
     * @param descripcion texto que verá el cliente en el formulario de pago
     * @param pagador     quién paga
     * @param urlRetorno  URL a la que la pasarela devuelve al cliente tras pagar
     */
    record SolicitudCobro(IntentoPagoId referencia, Dinero valor, String descripcion, Pagador pagador,
                          String urlRetorno) {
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
     * Cobro recién creado.
     *
     * @param transaccionId identificador del cobro en la pasarela
     * @param urlPago       URL del formulario de pago alojado por la pasarela
     */
    record CobroCreado(String transaccionId, String urlPago) {
    }

    /**
     * Estado de un cobro según la pasarela.
     *
     * @param estado estado normalizado del cobro
     * @param motivo explicación del rechazo; es nulo mientras el cobro no esté rechazado
     */
    record ResultadoCobro(EstadoCobro estado, String motivo) {
    }

    /** Estado de un cobro, ya traducido del vocabulario propio de cada pasarela. */
    enum EstadoCobro {
        /** El cliente todavía no termina de pagar, o la pasarela aún procesa el cobro. */
        PENDIENTE,
        /** El cobro se completó: el dinero fue cobrado. */
        APROBADO,
        /** El cobro no se completará (fallido, cancelado o revertido). */
        RECHAZADO
    }
}
