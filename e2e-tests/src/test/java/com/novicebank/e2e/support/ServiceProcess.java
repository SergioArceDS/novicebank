package com.novicebank.e2e.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ProcessBuilder.Redirect;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class ServiceProcess {

    private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

    private final String name;
    private final Path jar;
    private final Path workDirectory;
    private final int port;
    private final Map<String, String> environment;
    private final List<String> arguments;
    private final HttpClient http = HttpClient.newHttpClient();
    private Process process;

    ServiceProcess(String name, Path jar, Path workDirectory, int port, Map<String, String> environment,
                   List<String> arguments) {
        this.name = name;
        this.jar = jar;
        this.workDirectory = workDirectory;
        this.port = port;
        this.environment = Map.copyOf(environment);
        this.arguments = List.copyOf(arguments);
    }

    public URI baseUrl() {
        return URI.create("http://localhost:" + port);
    }

    public Path log() {
        return workDirectory.resolve(name + ".log");
    }

    public Path accessLog() {
        return workDirectory.resolve(name + "-access.log");
    }

    public String name() {
        return name;
    }

    public boolean isRunning() {
        return process != null && process.isAlive();
    }

    public synchronized void start() {
        if (isRunning()) {
            return;
        }
        if (!Files.isRegularFile(jar)) {
            throw new IllegalStateException("Missing " + jar + ". Package the service before running the e2e tests.");
        }
        List<String> command = new ArrayList<>(List.of(javaExecutable(), "-jar", jar.toString()));
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(workDirectory.toFile())
                .redirectErrorStream(true)
                .redirectOutput(Redirect.appendTo(log().toFile()));
        builder.environment().putAll(environment);
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start " + name, e);
        }
        awaitReadiness();
    }

    public synchronized void crash() {
        if (isRunning()) {
            process.destroyForcibly();
            try {
                process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public synchronized void stop() {
        if (!isRunning()) {
            return;
        }
        process.destroy();
        try {
            if (!process.waitFor(SHUTDOWN_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    private void awaitReadiness() {
        HttpRequest readiness = HttpRequest.newBuilder(baseUrl().resolve("/actuator/health/readiness")).GET().build();
        Instant deadline = Instant.now().plus(STARTUP_TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (!process.isAlive()) {
                throw new IllegalStateException(name + " exited during startup. See " + log());
            }
            if (isReady(readiness)) {
                return;
            }
            sleep();
        }
        stop();
        throw new IllegalStateException(name + " was not ready after " + STARTUP_TIMEOUT + ". See " + log());
    }

    private boolean isReady(HttpRequest readiness) {
        try {
            return http.send(readiness, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (IOException notListeningYet) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for " + name, e);
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }
}
