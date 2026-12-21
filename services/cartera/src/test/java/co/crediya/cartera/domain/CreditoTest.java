package co.crediya.cartera.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pruebas del agregado {@link Credito}: calendario francés, desembolso y las reglas del pago de cuotas.
 * Son pruebas de Java puro (sin Spring), rápidas y deterministas: el "ahora" se pasa como parámetro.
 */
class CreditoTest {

    private static final Instant DESEMBOLSO = Instant.parse("2026-12-17T10:00:00Z");
    private static final TasaInteres TASA = TasaInteres.deTexto("24.50");
    private static final Dinero MONTO = Dinero.pesos(10_000_000);
    /** Cuota calculada por el servicio de solicitudes para 10.000.000 a 12 meses al 24,50 % E.A. */
    private static final Dinero CUOTA = new Dinero(new BigDecimal("936496.68"));

    private static Credito credito(Dinero monto, int plazo, Dinero cuota) {
        return Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()), new ClienteId("CLI-001"),
                monto, plazo, TASA, cuota, DESEMBOLSO);
    }

    private static Credito credito12() {
        return credito(MONTO, 12, CUOTA);
    }

    private static Dinero sumaCapitales(Credito credito) {
        return credito.cuotas().stream().map(Cuota::capital).reduce(Dinero.CERO, Dinero::sumar);
    }

    // ---- Calendario ----

    @Test
    @DisplayName("los capitales de todas las cuotas suman exactamente el monto prestado")
    void capitalesSumanElMonto() {
        Credito credito = credito12();

        assertThat(credito.cuotas()).hasSize(12);
        assertThat(sumaCapitales(credito)).isEqualTo(MONTO);
        assertThat(credito.saldoPendiente()).isEqualTo(MONTO);
    }

    @Test
    @DisplayName("la última cuota absorbe el redondeo: paga todo el saldo y difiere de la cuota fija en centavos")
    void ultimaCuotaAbsorbeElRedondeo() {
        Credito credito = credito12();
        List<Cuota> cuotas = credito.cuotas();
        Cuota ultima = cuotas.get(11);

        // Las 11 primeras valen exactamente la cuota mensual aceptada por el cliente.
        assertThat(cuotas.subList(0, 11)).allSatisfy(c -> assertThat(c.valor()).isEqualTo(CUOTA));
        // La última paga lo que queda (capital) más su interés, y deja el saldo en cero.
        Dinero capitalPrevio = cuotas.subList(0, 11).stream().map(Cuota::capital).reduce(Dinero.CERO, Dinero::sumar);
        assertThat(ultima.capital()).isEqualTo(MONTO.restar(capitalPrevio));
        assertThat(ultima.valor()).isEqualTo(ultima.capital().sumar(ultima.interes()));
        BigDecimal diferencia = ultima.valor().valor().subtract(CUOTA.valor()).abs();
        assertThat(diferencia).isLessThan(new BigDecimal("1.00"));
    }

    @Test
    @DisplayName("el interés baja cada mes y el capital sube (valor = capital + interés)")
    void interesDecrece() {
        List<Cuota> cuotas = credito12().cuotas();

        for (int i = 1; i < cuotas.size(); i++) {
            assertThat(cuotas.get(i).interes()).isLessThan(cuotas.get(i - 1).interes());
        }
        for (int i = 1; i < cuotas.size() - 1; i++) {
            assertThat(cuotas.get(i).capital()).isGreaterThan(cuotas.get(i - 1).capital());
        }
        assertThat(cuotas).allSatisfy(c -> assertThat(c.capital().sumar(c.interes())).isEqualTo(c.valor()));
        // Primer interés: 10.000.000 x ~1,8429 % mensual (24,50 % E.A.), con la tasa de 12 decimales.
        assertThat(cuotas.get(0).interes().valor()).isEqualByComparingTo("184290.51");
    }

    @Test
    @DisplayName("el calendario cuadra para varios montos y plazos, incluido un plazo de 60 meses")
    void cuadraParaVariosPlazos() {
        for (int plazo : new int[] {6, 18, 36, 60}) {
            Dinero monto = Dinero.pesos(7_350_000);
            Dinero cuota = co.crediya.cartera.domain.CuotaDePrueba.cuotaFrancesa(monto, TASA, plazo);

            Credito credito = credito(monto, plazo, cuota);

            assertThat(credito.cuotas()).hasSize(plazo);
            assertThat(sumaCapitales(credito)).isEqualTo(monto);
            assertThat(credito.cuotas().get(plazo - 1).valor().valor().subtract(cuota.valor()).abs())
                    .isLessThan(new BigDecimal("2.00"));
        }
    }

    @Test
    @DisplayName("la primera cuota vence un mes después de la fecha del desembolso, y cada una un mes después de la anterior")
    void fechasDeVencimiento() {
        List<Cuota> cuotas = credito12().cuotas();

        assertThat(cuotas.get(0).fechaVencimiento()).isEqualTo(LocalDate.parse("2027-01-17"));
        assertThat(cuotas.get(11).fechaVencimiento()).isEqualTo(LocalDate.parse("2027-12-17"));
    }

    @Test
    @DisplayName("la fecha de desembolso es la de Bogotá, no la de UTC")
    void usaLaFechaDeBogota() {
        // 2027-01-01T03:00Z = 2026-12-31 22:00 en Bogotá (UTC-5): para el cliente todavía es 31 de diciembre.
        Credito credito = Credito.desembolsar(CreditoId.nuevo(), new SolicitudId(UUID.randomUUID()),
                new ClienteId("CLI-001"), MONTO, 12, TASA, CUOTA, Instant.parse("2027-01-01T03:00:00Z"));

        assertThat(credito.cuotas().get(0).fechaVencimiento()).isEqualTo(LocalDate.parse("2027-01-31"));
        assertThat(credito.cuotas().get(1).fechaVencimiento()).isEqualTo(LocalDate.parse("2027-02-28"));
        assertThat(credito.cuotas().get(2).fechaVencimiento()).isEqualTo(LocalDate.parse("2027-03-31"));
    }

    @Test
    @DisplayName("rechaza una cuota que no cubre el interés")
    void cuotaInsuficiente() {
        assertThatThrownBy(() -> credito(MONTO, 12, Dinero.pesos(100_000)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Límites defensivos del desembolso ----

    @Test
    @DisplayName("el plazo debe estar entre 1 y 360 meses: fuera de rango se rechaza sin construir el calendario")
    void plazoFueraDeLimites() {
        for (int plazo : new int[] {0, -1, Credito.PLAZO_MAXIMO_MESES + 1, 100_000, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> credito(MONTO, plazo, CUOTA))
                    .as("plazo " + plazo)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("entre 1 y 360");
        }
    }

    @Test
    @DisplayName("los límites del plazo (1 y 360 meses) se aceptan")
    void plazoEnLosExtremos() {
        Dinero cuotaA360 = CuotaDePrueba.cuotaFrancesa(MONTO, TASA, Credito.PLAZO_MAXIMO_MESES);
        // Con 1 mes la única cuota paga todo el saldo más el interés: la cuota fija no interviene.
        Credito unMes = credito(MONTO, Credito.PLAZO_MINIMO_MESES, CUOTA);
        Credito treintaAnios = credito(MONTO, Credito.PLAZO_MAXIMO_MESES, cuotaA360);

        assertThat(unMes.cuotas()).hasSize(1);
        assertThat(treintaAnios.cuotas()).hasSize(360);
    }

    @Test
    @DisplayName("el monto y la cuota mensual en cero se rechazan")
    void montoOCuotaEnCero() {
        assertThatThrownBy(() -> credito(Dinero.CERO, 12, CUOTA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> credito(MONTO, 12, Dinero.CERO)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Desembolso ----

    @Test
    @DisplayName("al desembolsar queda VIGENTE, con un movimiento DESEMBOLSO y el evento CreditoDesembolsado")
    void desembolso() {
        Credito credito = credito12();

        assertThat(credito.estado()).isEqualTo(EstadoCredito.VIGENTE);
        assertThat(credito.desembolsadoEn()).isEqualTo(DESEMBOLSO);
        assertThat(credito.cuotasPagadas()).isZero();
        assertThat(credito.proximaCuota()).hasValueSatisfying(c -> assertThat(c.numero()).isEqualTo(1));

        List<Movimiento> movimientos = credito.extraerMovimientosNuevos();
        assertThat(movimientos).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMovimiento.DESEMBOLSO);
            assertThat(m.valor()).isEqualTo(MONTO);
            assertThat(m.saldoDespues()).isEqualTo(MONTO);
            assertThat(m.numeroCuota()).isNull();
            assertThat(m.ocurridoEn()).isEqualTo(DESEMBOLSO);
        });
        assertThat(credito.extraerMovimientosNuevos()).isEmpty();

        List<EventoCredito> eventos = credito.extraerEventos();
        assertThat(eventos).singleElement().isInstanceOfSatisfying(CreditoDesembolsado.class, e -> {
            assertThat(e.creditoId()).isEqualTo(credito.id());
            assertThat(e.solicitudId()).isEqualTo(credito.solicitudId());
            assertThat(e.monto()).isEqualTo(MONTO);
        });
        assertThat(credito.extraerEventos()).isEmpty();
    }

    // ---- Pagos ----

    @Test
    @DisplayName("pagar la cuota 1 baja el saldo, registra el movimiento PAGO y el evento PagoAplicado")
    void pagaLaPrimeraCuota() {
        Credito credito = credito12();
        credito.extraerEventos();
        credito.extraerMovimientosNuevos();
        Instant ahora = DESEMBOLSO.plusSeconds(3600);

        credito.aplicarPago(1, ahora);

        Cuota pagada = credito.cuotas().get(0);
        assertThat(pagada.estado()).isEqualTo(EstadoCuota.PAGADA);
        assertThat(pagada.pagadaEn()).isEqualTo(ahora);
        assertThat(credito.cuotasPagadas()).isEqualTo(1);
        assertThat(credito.saldoPendiente()).isEqualTo(MONTO.restar(pagada.capital()));
        assertThat(credito.estado()).isEqualTo(EstadoCredito.VIGENTE);
        assertThat(credito.proximaCuota()).hasValueSatisfying(c -> assertThat(c.numero()).isEqualTo(2));

        assertThat(credito.extraerMovimientosNuevos()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMovimiento.PAGO);
            assertThat(m.valor()).isEqualTo(CUOTA);
            assertThat(m.numeroCuota()).isEqualTo(1);
            assertThat(m.saldoDespues()).isEqualTo(credito.saldoPendiente());
        });
        assertThat(credito.extraerEventos()).singleElement().isInstanceOfSatisfying(PagoAplicado.class, e -> {
            assertThat(e.numeroCuota()).isEqualTo(1);
            assertThat(e.valor()).isEqualTo(CUOTA);
            assertThat(e.saldoPendiente()).isEqualTo(credito.saldoPendiente());
            assertThat(e.clienteId()).isEqualTo(new ClienteId("CLI-001"));
        });
    }

    @Test
    @DisplayName("al pagar todas las cuotas en orden el crédito pasa a PAGADO con saldo 0,00")
    void pagaTodasLasCuotas() {
        Credito credito = credito12();

        for (int numero = 1; numero <= 12; numero++) {
            credito.aplicarPago(numero, DESEMBOLSO.plusSeconds(numero));
            assertThat(credito.estado()).isEqualTo(numero == 12 ? EstadoCredito.PAGADO : EstadoCredito.VIGENTE);
        }

        assertThat(credito.saldoPendiente().valor()).isEqualByComparingTo("0.00");
        assertThat(credito.cuotasPagadas()).isEqualTo(12);
        assertThat(credito.proximaCuota()).isEmpty();
    }

    @Test
    @DisplayName("404 CUOTA_NO_ENCONTRADA: el número de cuota no existe")
    void cuotaInexistente() {
        Credito credito = credito12();

        assertThatThrownBy(() -> credito.aplicarPago(13, DESEMBOLSO))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_NO_ENCONTRADA);
        assertThatThrownBy(() -> credito.aplicarPago(0, DESEMBOLSO))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("409 CUOTA_YA_PAGADA: una cuota no se paga dos veces")
    void cuotaYaPagada() {
        Credito credito = credito12();
        credito.aplicarPago(1, DESEMBOLSO);

        assertThatThrownBy(() -> credito.aplicarPago(1, DESEMBOLSO))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_YA_PAGADA);
    }

    @Test
    @DisplayName("422 CUOTA_FUERA_DE_ORDEN: no se puede pagar la cuota 3 antes de la 2")
    void cuotaFueraDeOrden() {
        Credito credito = credito12();
        credito.aplicarPago(1, DESEMBOLSO);

        assertThatThrownBy(() -> credito.aplicarPago(3, DESEMBOLSO))
                .isInstanceOf(ReglaDeNegocioException.class)
                .hasMessageContaining("cuota 2")
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_FUERA_DE_ORDEN);
        // El intento fallido no cambia nada.
        assertThat(credito.cuotasPagadas()).isEqualTo(1);
    }

    @Test
    @DisplayName("409 ESTADO_INVALIDO: un crédito ya PAGADO no admite más pagos")
    void creditoPagado() {
        Credito credito = credito(MONTO, 6, CuotaDePrueba.cuotaFrancesa(MONTO, TASA, 6));
        for (int numero = 1; numero <= 6; numero++) {
            credito.aplicarPago(numero, DESEMBOLSO);
        }

        assertThatThrownBy(() -> credito.aplicarPago(6, DESEMBOLSO))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.ESTADO_INVALIDO);
    }

    @Test
    @DisplayName("reconstituir devuelve el crédito sin eventos ni movimientos nuevos y con las cuotas ordenadas")
    void reconstituir() {
        Credito original = credito12();
        original.aplicarPago(1, DESEMBOLSO);
        List<Cuota> desordenadas = new java.util.ArrayList<>(original.cuotas());
        java.util.Collections.reverse(desordenadas);

        Credito copia = Credito.reconstituir(original.id(), original.solicitudId(), original.clienteId(),
                original.monto(), original.plazoMeses(), original.tasa(), original.cuotaMensual(),
                original.desembolsadoEn(), original.estado(), desordenadas);

        assertThat(copia.extraerEventos()).isEmpty();
        assertThat(copia.extraerMovimientosNuevos()).isEmpty();
        assertThat(copia.cuotas().get(0).numero()).isEqualTo(1);
        assertThat(copia.saldoPendiente()).isEqualTo(original.saldoPendiente());
        assertThat(copia.proximaCuota()).hasValueSatisfying(c -> assertThat(c.numero()).isEqualTo(2));
    }

    // ---- validarPago ----

    @Test
    @DisplayName("validarPago: devuelve la cuota siguiente sin cambiar nada del crédito")
    void validarPagoNoMuta() {
        Credito credito = credito12();

        Cuota cuota = credito.validarPago(1);

        assertThat(cuota.numero()).isEqualTo(1);
        assertThat(cuota.valor()).isEqualTo(CUOTA);
        assertThat(cuota.estaPagada()).isFalse();
        assertThat(credito.cuotasPagadas()).isZero();
        assertThat(credito.extraerEventos()).hasSize(1); // solo el de desembolso
        assertThat(credito.extraerMovimientosNuevos()).hasSize(1); // solo el desembolso
    }

    @Test
    @DisplayName("validarPago: una cuota inexistente responde CUOTA_NO_ENCONTRADA")
    void validarPagoCuotaInexistente() {
        Credito credito = credito12();

        for (int numero : new int[] {0, 13, -1}) {
            assertThatThrownBy(() -> credito.validarPago(numero))
                    .isInstanceOf(RecursoNoEncontradoException.class)
                    .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_NO_ENCONTRADA);
        }
    }

    @Test
    @DisplayName("validarPago: una cuota ya pagada responde CUOTA_YA_PAGADA")
    void validarPagoCuotaYaPagada() {
        Credito credito = credito12();
        credito.aplicarPago(1, DESEMBOLSO.plusSeconds(1));

        assertThatThrownBy(() -> credito.validarPago(1))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_YA_PAGADA);
    }

    @Test
    @DisplayName("validarPago: una cuota que no es la siguiente responde CUOTA_FUERA_DE_ORDEN")
    void validarPagoFueraDeOrden() {
        Credito credito = credito12();

        assertThatThrownBy(() -> credito.validarPago(3))
                .isInstanceOf(ReglaDeNegocioException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.CUOTA_FUERA_DE_ORDEN);
    }

    @Test
    @DisplayName("validarPago: un crédito pagado responde ESTADO_INVALIDO (antes que CUOTA_YA_PAGADA)")
    void validarPagoCreditoPagado() {
        Credito credito = credito12();
        for (int numero = 1; numero <= 12; numero++) {
            credito.aplicarPago(numero, DESEMBOLSO.plusSeconds(numero));
        }

        assertThatThrownBy(() -> credito.validarPago(12))
                .isInstanceOf(ConflictoDeEstadoException.class)
                .extracting(e -> ((CrediYaException) e).codigo()).isEqualTo(CodigoError.ESTADO_INVALIDO);
    }

    @Test
    @DisplayName("validarPago: la cuota inexistente se comprueba antes que el estado del crédito")
    void validarPagoRespetaElOrdenDeLasReglas() {
        Credito credito = credito12();
        for (int numero = 1; numero <= 12; numero++) {
            credito.aplicarPago(numero, DESEMBOLSO.plusSeconds(numero));
        }

        assertThatThrownBy(() -> credito.validarPago(99)).isInstanceOf(RecursoNoEncontradoException.class);
    }
}
