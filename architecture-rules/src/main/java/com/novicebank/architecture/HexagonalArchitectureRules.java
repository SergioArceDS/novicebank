package com.novicebank.architecture;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

public final class HexagonalArchitectureRules {

    private static final String DOMAIN = "..domain..";
    private static final String APPLICATION = "..application..";
    private static final String APPLICATION_SERVICES = "..application.service..";
    private static final String INFRASTRUCTURE = "..infrastructure..";
    private static final String INBOUND_ADAPTERS = "..infrastructure.in..";
    private static final String OUTBOUND_ADAPTERS = "..infrastructure.out..";

    @ArchTest
    public static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = classes()
            .that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage(DOMAIN, "java..", "org.jspecify..")
            .because("the domain holds the business rules and must not depend on frameworks or other layers")
            .allowEmptyShould(true);

    @ArchTest
    public static final ArchRule APPLICATION_DOES_NOT_DEPEND_ON_INFRASTRUCTURE = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE)
            .because("use cases talk to the outside world only through outbound ports")
            .allowEmptyShould(true);

    @ArchTest
    public static final ArchRule APPLICATION_DOES_NOT_USE_ADAPTER_TECHNOLOGIES = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage(
                    "jakarta.persistence..",
                    "jakarta.servlet..",
                    "org.springframework.web..",
                    "org.springframework.http..",
                    "org.springframework.data..",
                    "org.springframework.kafka..",
                    "org.apache.kafka..")
            .because("persistence, HTTP and messaging details belong to adapters")
            .allowEmptyShould(true);

    @ArchTest
    public static final ArchRule INBOUND_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS = noClasses()
            .that().resideInAPackage(INBOUND_ADAPTERS)
            .should().dependOnClassesThat().resideInAPackage(OUTBOUND_ADAPTERS)
            .because("inbound adapters must reach outbound adapters through the use cases")
            .allowEmptyShould(true);

    @ArchTest
    public static final ArchRule INFRASTRUCTURE_USES_PORTS_NOT_SERVICES = noClasses()
            .that().resideInAPackage(INFRASTRUCTURE)
            .should().dependOnClassesThat().resideInAPackage(APPLICATION_SERVICES)
            .because("adapters depend on port interfaces, never on use case implementations")
            .allowEmptyShould(true);

    private HexagonalArchitectureRules() {
    }
}
