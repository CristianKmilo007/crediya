package co.crediya.cartera.infrastructure.config;

import co.crediya.cartera.infrastructure.adapter.out.pasarela.OpenpayProperties;
import co.crediya.cartera.infrastructure.config.PagosProperties.TipoPasarela;

/**
 * Si guardar tarjetas está disponible y con qué datos públicos el navegador configura Openpay.js.
 *
 * <p>Está disponible solo con {@code PAGOS_PASARELA=openpay} y {@code OPENPAY_PUBLIC_KEY} configurada. Es la única
 * puerta por la que la configuración de Openpay llega a la capa web: solo contiene datos que el navegador necesita y
 * nunca la llave privada.
 *
 * @param disponible si guardar tarjetas está disponible
 * @param merchantId identificador del comercio (nulo si no está disponible)
 * @param llavePublica llave pública {@code pk_...} (nula si no está disponible)
 * @param sandbox si Openpay.js debe usar el sandbox
 */
public record TarjetasConfiguracion(boolean disponible, String merchantId, String llavePublica, boolean sandbox) {

    /** Las tarjetas están disponibles con {@code openpay} y una llave pública; en cualquier otro caso, no. */
    public static TarjetasConfiguracion de(PagosProperties pagos, OpenpayProperties openpay) {
        if (pagos.pasarela() != TipoPasarela.OPENPAY || !openpay.tieneLlavePublica()) {
            return new TarjetasConfiguracion(false, null, null, false);
        }
        return new TarjetasConfiguracion(true, openpay.merchantId(), openpay.llavePublica(), openpay.esSandbox());
    }
}
