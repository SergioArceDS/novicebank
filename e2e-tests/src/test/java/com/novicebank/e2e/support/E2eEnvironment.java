package com.novicebank.e2e.support;

import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class E2eEnvironment {

    private static final Path INFRASTRUCTURE = Path.of(System.getProperty("e2e.infrastructure.dir", "../infrastructure"));
    private static final Path WORK = Path.of(System.getProperty("e2e.work.dir", "target/e2e"));
    private static final List<String> NO_TELEMETRY_EXPORT = List.of(
            "--management.tracing.export.otlp.enabled=false",
            "--management.otlp.metrics.export.enabled=false");
    private static final E2eEnvironment INSTANCE = new E2eEnvironment();

    private final String demoPassword = secret();
    private final String accountDbPassword = secret();
    private final String transferDbPassword = secret();

    private final GenericContainer<?> postgres = new GenericContainer<>("postgres:18.7-alpine")
            .withEnv("POSTGRES_PASSWORD", secret())
            .withEnv("ACCOUNT_DB_PASSWORD", accountDbPassword)
            .withEnv("TRANSFER_DB_PASSWORD", transferDbPassword)
            .withEnv("NOTIFICATION_DB_PASSWORD", secret())
            .withCopyFileToContainer(
                    MountableFile.forHostPath(INFRASTRUCTURE.resolve("postgres/init/01-create-service-databases.sh"), 0755),
                    "/docker-entrypoint-initdb.d/01-create-service-databases.sh")
            .withExposedPorts(5432)
            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(2)));

    private final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false")
            .withCopyFileToContainer(MountableFile.forHostPath(INFRASTRUCTURE.resolve("kafka/create-topics.sh"), 0755),
                    "/opt/novicebank/create-topics.sh");

    private final GenericContainer<?> keycloak = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.3")
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", secret())
            .withEnv("KC_HEALTH_ENABLED", "true")
            .withEnv("NOVICEBANK_DEMO_PASSWORD", demoPassword)
            .withCopyFileToContainer(
                    MountableFile.forHostPath(INFRASTRUCTURE.resolve("keycloak/import/novicebank-realm.json")),
                    "/opt/keycloak/data/import/novicebank-realm.json")
            .withExposedPorts(8080, 9000)
            .waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofMinutes(3)));

    private ServiceProcess accountService;
    private boolean kafkaPaused;
    private ServiceProcess transferService;
    private boolean started;

    private E2eEnvironment() {
    }

    public static E2eEnvironment instance() {
        return INSTANCE;
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        Startables.deepStart(postgres, kafka, keycloak).join();
        createTopics();
        prepareWorkDirectory();

        int accountPort = freePort();
        accountService = new ServiceProcess("account-service",
                Path.of(System.getProperty("e2e.account-service.jar")), WORK, accountPort, Map.of(
                "SERVER_PORT", String.valueOf(accountPort),
                "ACCOUNT_DB_URL", jdbcUrl("account_db"),
                "ACCOUNT_DB_PASSWORD", accountDbPassword,
                "KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers(),
                "KEYCLOAK_ISSUER_URI", issuer(),
                "KEYCLOAK_JWK_SET_URI", issuer() + "/protocol/openid-connect/certs",
                "NOVICEBANK_MAX_ACCOUNTS_PER_CUSTOMER", "100",
                "NOVICEBANK_DEMO_DEPOSITS_PER_DAY", "100"), NO_TELEMETRY_EXPORT);
        int transferPort = freePort();
        transferService = new ServiceProcess("transfer-service",
                Path.of(System.getProperty("e2e.transfer-service.jar")), WORK, transferPort, Map.of(
                "SERVER_PORT", String.valueOf(transferPort),
                "TRANSFER_DB_URL", jdbcUrl("transfer_db"),
                "TRANSFER_DB_PASSWORD", transferDbPassword,
                "KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers(),
                "KEYCLOAK_ISSUER_URI", issuer(),
                "KEYCLOAK_JWK_SET_URI", issuer() + "/protocol/openid-connect/certs",
                "ACCOUNT_SERVICE_URL", accountService.baseUrl().toString()), NO_TELEMETRY_EXPORT);
        Runtime.getRuntime().addShutdownHook(new Thread(this::stopServices));
        accountService.start();
        transferService.start();
        started = true;
    }

    public ServiceProcess accountService() {
        return accountService;
    }

    public ServiceProcess transferService() {
        return transferService;
    }

    public synchronized void pauseKafka() {
        if (!kafkaPaused) {
            kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
            kafkaPaused = true;
        }
    }

    public synchronized void resumeKafka() {
        if (kafkaPaused) {
            kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec();
            kafkaPaused = false;
        }
    }

    public Customer customer(String username) {
        return new Customer(username, demoPassword, URI.create(issuer()), accountService.baseUrl(),
                transferService.baseUrl());
    }

    private void createTopics() {
        try {
            ExecResult result = kafka.execInContainer("bash", "-c",
                    "BOOTSTRAP_SERVER=localhost:9093 /bin/bash /opt/novicebank/create-topics.sh");
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Could not create the topics: " + result.getStderr());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void stopServices() {
        if (transferService != null) {
            transferService.stop();
        }
        if (accountService != null) {
            accountService.stop();
        }
    }

    private String jdbcUrl(String database) {
        return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + database;
    }

    private String issuer() {
        return "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(8080) + "/realms/novicebank";
    }

    private static void prepareWorkDirectory() {
        try {
            Files.createDirectories(WORK);
            for (String log : List.of("account-service.log", "transfer-service.log")) {
                Files.deleteIfExists(WORK.resolve(log));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String secret() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
