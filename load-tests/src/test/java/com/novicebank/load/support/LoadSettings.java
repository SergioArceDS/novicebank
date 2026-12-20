package com.novicebank.load.support;

import io.gatling.javaapi.core.OpenInjectionStep;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.rampUsersPerSec;

public record LoadSettings(
        URI gateway,
        URI issuer,
        String password,
        double usersPerSecond,
        Duration rampUp,
        Duration steady,
        Duration settleTimeout,
        int p95Millis,
        double maxFailedPercent) {

    private static final String PASSWORD_VARIABLE = "NOVICEBANK_DEMO_PASSWORD";

    public static LoadSettings forSimulation(SimulationDefaults defaults) {
        return new LoadSettings(
                URI.create(property("load.gateway-url", "http://localhost:8080")),
                URI.create(property("load.issuer-url", "http://localhost:8180/realms/novicebank")),
                demoPassword(),
                Double.parseDouble(property("load.rate", String.valueOf(defaults.usersPerSecond()))),
                Duration.ofSeconds(Long.parseLong(property("load.ramp-seconds", "20"))),
                Duration.ofSeconds(Long.parseLong(property("load.steady-seconds", "120"))),
                Duration.ofSeconds(Long.parseLong(property("load.settle-timeout-seconds", "30"))),
                Integer.parseInt(property("load.p95-ms", String.valueOf(defaults.p95Millis()))),
                Double.parseDouble(property("load.max-failed-percent", "1")));
    }

    public OpenInjectionStep[] openInjection() {
        return new OpenInjectionStep[]{
                rampUsersPerSec(1).to(usersPerSecond).during(rampUp),
                constantUsersPerSec(usersPerSecond).during(steady)};
    }

    private static String property(String name, String fallback) {
        return System.getProperty(name, fallback);
    }

    private static String demoPassword() {
        return Optional.ofNullable(System.getenv(PASSWORD_VARIABLE))
                .filter(value -> !value.isBlank())
                .or(LoadSettings::passwordFromEnvFile)
                .orElseThrow(() -> new IllegalStateException(PASSWORD_VARIABLE + " is not set and .env has no value"));
    }

    private static Optional<String> passwordFromEnvFile() {
        Path envFile = Path.of(property("load.env-file", "../.env"));
        if (!Files.isRegularFile(envFile)) {
            return Optional.empty();
        }
        try (var lines = Files.lines(envFile)) {
            return lines.map(String::trim)
                    .filter(line -> line.startsWith(PASSWORD_VARIABLE + "="))
                    .map(line -> line.substring(PASSWORD_VARIABLE.length() + 1))
                    .findFirst();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public record SimulationDefaults(double usersPerSecond, int p95Millis) {
    }
}
