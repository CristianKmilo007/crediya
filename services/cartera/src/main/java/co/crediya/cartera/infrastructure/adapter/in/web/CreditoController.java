package co.crediya.cartera.infrastructure.adapter.in.web;

import co.crediya.cartera.application.port.in.ConfirmarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.IniciarPagoEnLineaUseCase;
import co.crediya.cartera.application.port.in.ListarMisCreditosUseCase;
import co.crediya.cartera.application.port.in.ListarMovimientosUseCase;
import co.crediya.cartera.application.port.in.ObtenerCreditoUseCase;
import co.crediya.cartera.application.port.in.PagarCuotaUseCase;
import co.crediya.cartera.domain.ClienteId;
import co.crediya.cartera.domain.CreditoId;
import co.crediya.cartera.domain.IntentoPagoId;
import co.crediya.cartera.infrastructure.config.PagosProperties;
import co.crediya.cartera.infrastructure.config.TarjetasConfiguracion;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptador de entrada HTTP de cartera: el cliente consulta sus créditos, su calendario y sus movimientos, y paga
 * cuotas. El rol CLIENTE se exige en {@code SecurityConfig} (reglas por URL), no aquí.
 *
 * <p>La identidad del cliente sale SIEMPRE del token ({@code clienteId}), nunca del cuerpo ni de la URL: así un
 * cliente no puede ver ni pagar créditos de otro. Si el crédito es de otro cliente, los casos de uso responden 404.
 *
 * <p>{@code @AuthenticationPrincipal Jwt} inyecta el token ya validado; es parecido a leer
 * {@code request.user} en un guard de NestJS con Passport.
 *
 * <p>Validación de formato: las anotaciones de Bean Validation ({@code @Min}, {@code @NotBlank}...) en los
 * parámetros hacen que Spring rechace la petición con 400 DATOS_INVALIDOS antes de entrar al método (equivalente a los
 * {@code Pipes} de validación de NestJS). Las reglas de negocio, en cambio, viven en el dominio.
 */
@RestController
@RequestMapping("/api/creditos")
class CreditoController {

    private final ListarMisCreditosUseCase listarMios;
    private final ObtenerCreditoUseCase obtener;
    private final ListarMovimientosUseCase listarMovimientos;
    private final PagarCuotaUseCase pagar;
    private final IniciarPagoEnLineaUseCase iniciarPagoEnLinea;
    private final ConfirmarPagoEnLineaUseCase confirmarPagoEnLinea;
    private final PagosProperties pagos;
    private final TarjetasConfiguracion tarjetas;

    CreditoController(ListarMisCreditosUseCase listarMios, ObtenerCreditoUseCase obtener,
                      ListarMovimientosUseCase listarMovimientos, PagarCuotaUseCase pagar,
                      IniciarPagoEnLineaUseCase iniciarPagoEnLinea,
                      ConfirmarPagoEnLineaUseCase confirmarPagoEnLinea, PagosProperties pagos,
                      TarjetasConfiguracion tarjetas) {
        this.listarMios = listarMios;
        this.obtener = obtener;
        this.listarMovimientos = listarMovimientos;
        this.pagar = pagar;
        this.iniciarPagoEnLinea = iniciarPagoEnLinea;
        this.confirmarPagoEnLinea = confirmarPagoEnLinea;
        this.pagos = pagos;
        this.tarjetas = tarjetas;
    }

    /** Los créditos del cliente, el más reciente primero. */
    @GetMapping
    List<CreditoResumenResponse> mios(@AuthenticationPrincipal Jwt token) {
        return listarMios.listar(cliente(token)).stream().map(CreditoResumenResponse::de).toList();
    }

    /** Un crédito propio con su calendario completo de cuotas. */
    @GetMapping("/{id}")
    CreditoDetalleResponse detalle(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return CreditoDetalleResponse.de(obtener.obtener(new CreditoId(id), cliente(token)));
    }

    /**
     * Una página del historial de movimientos, del más reciente al más antiguo.
     *
     * @param antesDe cursor opcional: instante ISO-8601; sin él se devuelve la primera página
     * @param limite  tamaño de página, de 1 a 100 (20 por defecto)
     */
    @GetMapping("/{id}/movimientos")
    MovimientosResponse movimientos(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                    @RequestParam(required = false) Instant antesDe,
                                    @RequestParam(defaultValue = "20")
                                    @Min(value = 1, message = "limite: debe ser al menos 1")
                                    @Max(value = 100, message = "limite: debe ser como máximo 100") int limite) {
        return MovimientosResponse.de(
                listarMovimientos.listar(new CreditoId(id), cliente(token), antesDe, limite));
    }

    /**
     * Paga la cuota {@code numero} completa. El encabezado {@code Idempotency-Key} es obligatorio (hasta 100
     * caracteres): el cliente genera una llave única por intento de pago, y repetirla responde 409 PAGO_DUPLICADO.
     */
    @PostMapping("/{id}/cuotas/{numero}/pago")
    PagoResponse pagar(@AuthenticationPrincipal Jwt token, @PathVariable UUID id, @PathVariable int numero,
                       @RequestHeader(name = "Idempotency-Key", required = false)
                       @NotBlank(message = "Idempotency-Key: el encabezado es obligatorio")
                       @Size(max = 100, message = "Idempotency-Key: debe tener como máximo 100 caracteres")
                       String llaveIdempotencia) {
        return PagoResponse.de(pagar.pagar(new CreditoId(id), cliente(token), numero, llaveIdempotencia));
    }

    /**
     * Empieza a pagar la cuota {@code numero} en la pasarela en línea y devuelve la URL del formulario de pago, a la
     * que el frontend envía al cliente. No lleva cuerpo ni {@code Idempotency-Key}: repetir la petición devuelve el
     * mismo intento (mientras siga pendiente) sin crear otro cobro. El nombre del cliente sale del claim
     * {@code nombre} del token.
     */
    @PostMapping("/{id}/cuotas/{numero}/pago-en-linea")
    PagoEnLineaResponse pagarEnLinea(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                     @PathVariable int numero) {
        return PagoEnLineaResponse.de(iniciarPagoEnLinea.iniciar(new CreditoId(id), cliente(token),
                token.getClaimAsString("nombre"), numero));
    }

    /**
     * Confirma un pago en línea cuando el cliente vuelve de la pasarela: cartera le pregunta a la pasarela cómo quedó el
     * cobro (nunca confía en lo que traiga la URL de retorno) y, si se completó, aplica el pago a la cuota. Es seguro
     * repetirlo: el pago se aplica una sola vez. El intento de otro cliente, o uno inexistente, responde 404.
     */
    @PostMapping("/pagos/intentos/{intentoId}/confirmacion")
    PagoEnLineaResponse confirmarPagoEnLinea(@AuthenticationPrincipal Jwt token, @PathVariable UUID intentoId) {
        return PagoEnLineaResponse.de(confirmarPagoEnLinea.confirmar(new IntentoPagoId(intentoId), cliente(token)));
    }

    /**
     * Qué modo de pago está activo ({@code simulada} u {@code openpay}); el frontend decide con él cómo pagar. Con
     * {@code openpay} y una llave pública configurada, trae además los datos públicos con los que el navegador configura
     * Openpay.js para guardar tarjetas (nunca la llave privada); en cualquier otro caso, {@code tarjetas} es nulo.
     */
    @GetMapping("/pagos/pasarela")
    PasarelaResponse pasarela() {
        PasarelaResponse.Tarjetas datos = tarjetas.disponible()
                ? new PasarelaResponse.Tarjetas(tarjetas.merchantId(), tarjetas.llavePublica(), tarjetas.sandbox())
                : null;
        return new PasarelaResponse(pagos.pasarela().nombre(), datos);
    }

    private static ClienteId cliente(Jwt token) {
        return new ClienteId(token.getClaimAsString("clienteId"));
    }
}
