package co.crediya.cartera.application.port.out;

import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.Dinero;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.domain.Tarjeta;
import java.util.List;
import java.util.Optional;

/**
 * Puerto de salida: las tarjetas que los clientes guardan en la pasarela de pagos. La aplicación define qué necesita;
 * la infraestructura decide cómo (aquí, la API de Openpay).
 *
 * <p>Todas las operaciones sobre tarjetas reciben el identificador del cliente EN LA PASARELA (no el de CrediYa), de
 * modo que un cliente solo puede ver o borrar sus propias tarjetas. El número de la tarjeta nunca pasa por aquí: solo el
 * token que el navegador obtuvo directamente de la pasarela.
 *
 * <p>Los fallos de la pasarela se traducen a excepciones de negocio (tarjeta ya guardada, número inválido, vencida,
 * rechazada por el banco, token inválido, tarjeta inexistente) o a {@link PasarelaNoDisponibleException} (tiempo
 * agotado, error 5xx, red).
 */
public interface TarjetasPasarelaPort {

    /** Texto del 409 cuando el cliente ya tenía esa tarjeta, tanto si lo dice la pasarela como si lo descubre CrediYa. */
    String MENSAJE_YA_GUARDADA = "Esta tarjeta ya está guardada.";

    /** Nombre corto de la pasarela, por ejemplo {@code openpay}; es la clave con que se guarda el cliente. */
    String nombre();

    /**
     * Crea el cliente en la pasarela con el identificador de CrediYa como referencia externa o, si ya existía, lo
     * busca por esa referencia.
     *
     * @return identificador del cliente en la pasarela
     */
    String crearOBuscarCliente(ClienteId clienteId, String nombreCliente);

    /**
     * Busca al cliente en la pasarela por el identificador de CrediYa, sin crearlo.
     *
     * @return identificador del cliente en la pasarela, o vacío si la pasarela no lo conoce
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible
     */
    Optional<String> buscarCliente(ClienteId clienteId);

    /**
     * Guarda en el cliente la tarjeta que corresponde al token (y a la sesión del dispositivo para el antifraude). La
     * pasarela puede aceptar una tarjeta que el cliente ya tenía: quien llama debe revisarlo ({@link Tarjeta#repite}).
     */
    Tarjeta guardarTarjeta(String clientePasarelaId, String tokenId, String deviceSessionId);

    /** Las tarjetas guardadas del cliente; vacía si no tiene ninguna. */
    List<Tarjeta> listarTarjetas(String clientePasarelaId);

    /**
     * Borra una tarjeta del cliente.
     *
     * @throws co.crediya.cartera.domain.RecursoNoEncontradoException si el cliente no tiene esa tarjeta
     */
    void eliminarTarjeta(String clientePasarelaId, String tarjetaId);

    /**
     * La tarjeta del cliente con ese identificador, o vacío si el cliente no la tiene. Sirve para comprobar, antes de
     * crear un intento de pago, que la tarjeta existe y es suya.
     *
     * @throws PasarelaNoDisponibleException si la pasarela no está disponible
     */
    Optional<Tarjeta> buscarTarjeta(String clientePasarelaId, String tarjetaId);

    /**
     * Cobra el valor de una cuota a una tarjeta guardada del cliente.
     *
     * <p>Resultados esperados (un rechazo del banco o una tarjeta que ya no existe no son excepciones, son un
     * {@link ResultadoCobroConTarjeta}). Cuando no se puede saber si la pasarela cobró (tiempo agotado, error de red o
     * 5xx, o una respuesta ilegible) el resultado es {@link Resultado#INCIERTO}: el cobro pudo haberse hecho y quien
     * llama nunca debe darlo por fallido sin preguntarle a la pasarela.
     *
     * @throws PasarelaNoDisponibleException si la pasarela rechazó la solicitud por un motivo que no es del cliente ni de
     *         la tarjeta (por ejemplo, una solicitud mal formada o una llave inválida): el cobro no se hizo
     */
    ResultadoCobroConTarjeta cobrarConTarjeta(String clientePasarelaId, SolicitudCobroConTarjeta solicitud);

    /**
     * Datos del cobro a una tarjeta guardada.
     *
     * @param referencia      identificador del intento; viaja como referencia del cobro ({@code order_id}), con la que
     *                        se lo encuentra después
     * @param valor           valor de la cuota, con dos decimales; la pasarela cobra en pesos enteros, redondeado hacia
     *                        arriba
     * @param descripcion     texto del cobro
     * @param tarjetaId       tarjeta que se cobra
     * @param deviceSessionId sesión del dispositivo para el antifraude
     * @param urlRetorno      página a la que el banco devuelve al cliente después de un 3D Secure
     */
    record SolicitudCobroConTarjeta(IntentoPagoId referencia, Dinero valor, String descripcion, String tarjetaId,
                                    String deviceSessionId, String urlRetorno) {

        /** No imprime la tarjeta ni la sesión del dispositivo: no deben llegar nunca a un registro. */
        @Override
        public String toString() {
            return "SolicitudCobroConTarjeta[referencia=" + referencia + "]";
        }
    }

    /** Cómo respondió la pasarela a un cobro con tarjeta guardada. */
    enum Resultado {
        /** El cobro se completó: el dinero fue cobrado. */
        COMPLETADO,
        /** El cobro sigue en marcha (el banco confirma o pide 3D Secure); puede traer la URL del 3D Secure. */
        EN_CURSO,
        /** El banco o la pasarela rechazó el cobro, o la tarjeta ya no existe: no se cobró nada. */
        RECHAZADO,
        /** No se sabe si se cobró: hay que preguntarle a la pasarela por la referencia del intento. */
        INCIERTO
    }

    /**
     * Resultado del cobro.
     *
     * @param resultado     qué pasó
     * @param transaccionId identificador del cobro en la pasarela; nulo si la pasarela no lo entregó o no hubo cobro
     * @param urlPago       solo en EN_CURSO: página segura (https) de 3D Secure; nula si no hay
     * @param motivo        solo en RECHAZADO: explicación corta en español, apta para mostrar al cliente
     */
    record ResultadoCobroConTarjeta(Resultado resultado, String transaccionId, String urlPago, String motivo) {
    }
}
