package com.novicebank.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HexagonalArchitectureRulesTest {

    private static final String FIXTURES = "com.novicebank.architecture.fixtures.";

    private static final List<ArchRule> ALL_RULES = List.of(
            HexagonalArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE,
            HexagonalArchitectureRules.APPLICATION_DOES_NOT_DEPEND_ON_INFRASTRUCTURE,
            HexagonalArchitectureRules.APPLICATION_DOES_NOT_USE_ADAPTER_TECHNOLOGIES,
            HexagonalArchitectureRules.INBOUND_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS,
            HexagonalArchitectureRules.INFRASTRUCTURE_USES_PORTS_NOT_SERVICES);

    @Test
    void compliantServicePassesEveryRule() {
        JavaClasses classes = importFixture("compliant");

        assertThat(classes).isNotEmpty();
        ALL_RULES.forEach(rule -> assertThat(rule.evaluate(classes).hasViolation())
                .as(rule.getDescription())
                .isFalse());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("violations")
    void ruleDetectsItsViolation(String fixture, ArchRule rule) {
        JavaClasses classes = importFixture("violations." + fixture);

        assertThat(rule.evaluate(classes).hasViolation()).isTrue();
    }

    static Stream<Arguments> violations() {
        return Stream.of(
                Arguments.of("domainleak", HexagonalArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE),
                Arguments.of("applicationleak", HexagonalArchitectureRules.APPLICATION_DOES_NOT_DEPEND_ON_INFRASTRUCTURE),
                Arguments.of("jpainapplication", HexagonalArchitectureRules.APPLICATION_DOES_NOT_USE_ADAPTER_TECHNOLOGIES),
                Arguments.of("adaptershortcut", HexagonalArchitectureRules.INBOUND_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS),
                Arguments.of("serviceinjection", HexagonalArchitectureRules.INFRASTRUCTURE_USES_PORTS_NOT_SERVICES));
    }

    private static JavaClasses importFixture(String name) {
        return new ClassFileImporter().importPackages(FIXTURES + name);
    }
}
