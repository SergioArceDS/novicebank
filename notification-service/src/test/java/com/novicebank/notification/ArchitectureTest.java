package com.novicebank.notification;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

@AnalyzeClasses(packages = "com.novicebank.notification", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule layersOnlyCallDownwards = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Config").definedBy("..config..")
            .layer("Messaging").definedBy("..messaging..")
            .layer("Scheduling").definedBy("..scheduling..")
            .layer("Service").definedBy("..service..")
            .layer("Repository").definedBy("..repository..")
            .layer("Client").definedBy("..client..")
            .whereLayer("Config").mayNotBeAccessedByAnyLayer()
            .whereLayer("Messaging").mayOnlyBeAccessedByLayers("Config")
            .whereLayer("Scheduling").mayNotBeAccessedByAnyLayer()
            .whereLayer("Service").mayOnlyBeAccessedByLayers("Messaging", "Scheduling", "Config")
            .whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")
            .whereLayer("Client").mayOnlyBeAccessedByLayers("Service", "Config")
            .because("work enters through messaging and scheduling, decisions live in services, and SQL, Keycloak "
                    + "and SMTP stay behind repositories and clients");

    @ArchTest
    static final ArchRule noticeModelIsFrameworkFree = classes()
            .that().resideInAPackage("..notice..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("..notice..", "java..", "org.jspecify..")
            .because("the notice model holds the rules of who is notified and must not depend on frameworks");
}
