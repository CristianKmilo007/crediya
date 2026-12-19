package co.crediya.notificaciones.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Pruebas de arquitectura: convierten la regla de dependencias hexagonal en pruebas que fallan si alguien
 * la rompe. Es como un linter de importaciones ({@code eslint-plugin-boundaries}) pero verificando el
 * código compilado.
 *
 * <pre>
 *   infrastructure  ->  application  ->  domain
 *   (nada apunta hacia afuera)
 * </pre>
 */
@AnalyzeClasses(packages = "co.crediya.notificaciones", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaTest {

    private static final String DOMINIO = "co.crediya.notificaciones.domain..";
    private static final String APLICACION = "co.crediya.notificaciones.application..";
    private static final String INFRAESTRUCTURA = "co.crediya.notificaciones.infrastructure..";

    @ArchTest
    static final ArchRule el_dominio_solo_depende_del_jdk =
            classes().that().resideInAPackage(DOMINIO)
                    .should().onlyDependOnClassesThat()
                    .resideInAnyPackage(DOMINIO, "java..")
                    .because("el dominio es Java puro: sin Spring, JPA, Jackson ni nada de infraestructura");

    @ArchTest
    static final ArchRule la_aplicacion_solo_depende_del_dominio_el_jdk_transactional_y_slf4j =
            classes().that().resideInAPackage(APLICACION)
                    .should().onlyDependOnClassesThat()
                    .resideInAnyPackage(APLICACION, DOMINIO, "java..", "org.springframework.transaction.annotation..",
                            "org.slf4j..")
                    .because("la aplicación orquesta el dominio; su única anotación de framework permitida es @Transactional "
                            + "y puede escribir en el registro mediante la fachada SLF4J (la advertencia de un SMS fallido)");

    @ArchTest
    static final ArchRule el_dominio_no_depende_de_la_aplicacion_ni_de_la_infraestructura =
            noClasses().that().resideInAPackage(DOMINIO)
                    .should().dependOnClassesThat().resideInAnyPackage(APLICACION, INFRAESTRUCTURA);

    @ArchTest
    static final ArchRule la_aplicacion_no_depende_de_la_infraestructura =
            noClasses().that().resideInAPackage(APLICACION)
                    .should().dependOnClassesThat().resideInAPackage(INFRAESTRUCTURA);

    @ArchTest
    static final ArchRule los_casos_de_uso_no_usan_estereotipos_de_spring =
            classes().that().resideInAPackage("co.crediya.notificaciones.application.usecase..")
                    .should().notBeAnnotatedWith("org.springframework.stereotype.Component")
                    .andShould().notBeAnnotatedWith("org.springframework.stereotype.Service")
                    .because("se registran con @Bean en infrastructure.config; deben poder proxificarse para @Transactional");

    @ArchTest
    static final ArchRule las_clases_de_casos_de_uso_no_son_final =
            classes().that().resideInAPackage("co.crediya.notificaciones.application.usecase..")
                    .should().notHaveModifier(com.tngtech.archunit.core.domain.JavaModifier.FINAL)
                    .because("@Transactional funciona con una subclase proxy (CGLIB), que no puede extender una clase final");

    @ArchTest
    static final ArchRule los_adaptadores_de_salida_no_dependen_de_los_de_entrada =
            noClasses().that().resideInAPackage("co.crediya.notificaciones.infrastructure.adapter.out..")
                    .should().dependOnClassesThat().resideInAPackage("co.crediya.notificaciones.infrastructure.adapter.in..")
                    .because("los adaptadores de salida (base de datos, RabbitMQ, Redis) no conocen la capa web");

    @ArchTest
    static final ArchRule los_adaptadores_de_entrada_no_dependen_de_los_de_salida =
            noClasses().that().resideInAPackage("co.crediya.notificaciones.infrastructure.adapter.in..")
                    .should().dependOnClassesThat().resideInAPackage("co.crediya.notificaciones.infrastructure.adapter.out..")
                    .because("la web y los oyentes hablan con los casos de uso (puertos), nunca con la base de datos directamente");

    @ArchTest
    static final ArchRule solo_la_infraestructura_usa_jpa =
            noClasses().that().resideOutsideOfPackage(INFRAESTRUCTURA)
                    .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework.data..")
                    .because("las entidades y repositorios de JPA son un detalle de infraestructura");
}
