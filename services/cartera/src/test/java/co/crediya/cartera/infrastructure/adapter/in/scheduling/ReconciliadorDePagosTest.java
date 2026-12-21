package co.crediya.cartera.infrastructure.adapter.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase;
import co.crediya.cartera.application.port.in.ReconciliarPagosEnLineaUseCase.Resumen;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Pruebas del componente programado del reconciliador, sin base de datos ni pasarela: solo el contexto mínimo de Spring
 * con el scheduling activo y un caso de uso simulado. Comprueban cuándo existe el componente (solo con {@code openpay} y
 * habilitado) y que Spring entiende el intervalo configurado y llama al caso de uso.
 */
class ReconciliadorDePagosTest {

    /** Caso de uso simulado, compartido con la configuración de abajo (una por prueba, se reinicia en cada una). */
    private static ReconciliarPagosEnLineaUseCase casoDeUso;

    @Configuration
    @EnableScheduling
    @Import(ReconciliadorDePagos.class)
    static class Configuracion {
        @Bean
        ReconciliarPagosEnLineaUseCase casoDeUso() {
            return casoDeUso;
        }
    }

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(Configuracion.class);

    @BeforeEach
    void preparar() {
        casoDeUso = mock(ReconciliarPagosEnLineaUseCase.class);
        when(casoDeUso.reconciliar()).thenReturn(new Resumen(0, 0, 0));
    }

    @Test
    @DisplayName("con openpay y habilitado, el componente existe y el caso de uso se invoca cada intervalo (formato 1s)")
    void correConOpenpay() {
        contexto.withPropertyValues("crediya.pagos.pasarela=openpay",
                        "crediya.pagos.reconciliacion.intervalo=1s")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ReconciliadorDePagos.class);
                    verify(casoDeUso, timeout(5_000).atLeastOnce()).reconciliar();
                });
    }

    @Test
    @DisplayName("un fallo del caso de uso no rompe el componente: la próxima pasada se ejecuta igual")
    void unFalloNoDetieneLasPasadas() {
        when(casoDeUso.reconciliar()).thenThrow(new IllegalStateException("base de datos caída"))
                .thenReturn(new Resumen(1, 1, 0));

        contexto.withPropertyValues("crediya.pagos.pasarela=openpay",
                        "crediya.pagos.reconciliacion.intervalo=1s")
                .run(ctx -> verify(casoDeUso, timeout(8_000).atLeast(2)).reconciliar());
    }

    @Test
    @DisplayName("con el modo simulado el componente no existe y el caso de uso nunca se invoca")
    void noExisteConSimulada() {
        contexto.withPropertyValues("crediya.pagos.pasarela=simulada")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(ReconciliadorDePagos.class));
        contexto.run(ctx -> assertThat(ctx).doesNotHaveBean(ReconciliadorDePagos.class));
    }

    @Test
    @DisplayName("con openpay pero habilitada=false el componente no existe: las pruebas lo apagan así")
    void noExisteSiEstaDeshabilitado() {
        contexto.withPropertyValues("crediya.pagos.pasarela=openpay",
                        "crediya.pagos.reconciliacion.habilitada=false")
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(ReconciliadorDePagos.class);
                    verify(casoDeUso, never()).reconciliar();
                });
    }

    @Test
    @DisplayName("el nombre del modo no distingue mayúsculas, como en la condición del adaptador de Openpay")
    void ignoraMayusculas() {
        contexto.withPropertyValues("crediya.pagos.pasarela=OPENPAY")
                .run(ctx -> assertThat(ctx).hasSingleBean(ReconciliadorDePagos.class));
    }
}
