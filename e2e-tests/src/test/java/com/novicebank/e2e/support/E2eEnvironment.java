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
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.awaitility.Awaitility.await;

public final class E2eEnvironment {

    private static final Path INFRASTRUCTURE = Path.of(System.getProperty("e2e.infrastructure.dir", "../infrastructure"));
    private static final Path WORK = Path.of(System.getProperty("e2e.work.dir", "target/e2e"));
    private static final List<String> NO_TELEMETRY_EXPORT = List.of(
            "--management.tracing.export.otlp.enabled=false",
            "--management.logging.export.otlp.enabled=false",
            "--management.otlp.metrics.export.enabled=false");
    private static final String ACCOUNT_SERVICE = "ACCOUNT-SERVICE";
    private static final String TRANSFER_SERVICE = "TRANSFER-SERVICE";
    private static final String API_GATEWAY = "API-GATEWAY";
    private static final int SMTP_PORT = 1025;
    private static final int MAILPIT_API_PORT = 8025;
    private static final Duration REGISTRATION_TIMEOUT = Duration.ofMinutes(1);
    private static final Duration CLIENT_REGISTRY_REFRESH = Duration.ofSeconds(6);
    private static final Duration CIRCUIT_RECOVERY_TIMEOUT = Duration.ofSeconds(30);
    private static final String RECONCILIATION_WINDOW = "20s";
    private static final String UNLIMITED_REQUESTS = "1000000";
    private static final Map<String, String> RANDOM_NETWORK_FAULTS = Map.of(
            "SIMULATOR_UNAVAILABLE_RATE", "0.2",
            "SIMULATOR_LOST_RESPONSE_RATE", "0.05",
            "SIMULATOR_DELAY_RATE", "0.25",
            "SIMULATOR_MAX_DELAY", "2s");
    private static final E2eEnvironment INSTANCE = new E2eEnvironment();

    private final String demoPassword = secret();
    private final String accountDbPassword = secret();
    private final String transferDbPassword = secret();
    private final String notificationDbPassword = secret();
    private final String notificationClientSecret = secret();

    private final GenericContainer<?> postgres = new GenericContainer<>("postgres:18.7-alpine")
            .withEnv("POSTGRES_PASSWORD", secret())
            .withEnv("ACCOUNT_DB_PASSWORD", accountDbPassword)
            .withEnv("TRANSFER_DB_PASSWORD", transferDbPassword)
            .withEnv("NOTIFICATION_DB_PASSWORD", notificationDbPassword)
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
            .withEnv("NOTIFICATION_SERVICE_CLIENT_SECRET", notificationClientSecret)
            .withCopyFileToContainer(
                    MountableFile.forHostPath(INFRASTRUCTURE.resolve("keycloak/import/novicebank-realm.json")),
                    "/opt/keycloak/data/import/novicebank-realm.json")
            .withExposedPorts(8080, 9000)
            .waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofMinutes(3)));

    private final GenericContainer<?> mailpit = new GenericContainer<>("axllent/mailpit:v1.35.1")
            .withEnv("MP_MAX_MESSAGES", "0")
            .withExposedPorts(SMTP_PORT, MAILPIT_API_PORT)
            .waitingFor(Wait.forHttp("/api/v1/info").forPort(MAILPIT_API_PORT));

    private ServiceProcess clearingNetwork;
    private ServiceProcess unreliableClearingNetwork;
    private ClearingNetworkAdmin clearingNetworkAdmin;
    private ServiceProcess discoveryServer;
    private ServiceRegistry registry;
    private List<ServiceProcess> accountServices;
    private boolean kafkaPaused;
    private ServiceProcess transferService;
    private ServiceProcess apiGateway;
    private ServiceProcess notificationService;
    private boolean mailServerPaused;
    private CircuitBreakers transferCircuitBreakers;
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
        Startables.deepStart(postgres, kafka, keycloak, mailpit).join();
        createTopics();
        prepareWorkDirectory();

        int clearingNetworkPort = freePort();
        clearingNetwork = clearingNetwork("clearing-network-simulator", clearingNetworkPort, Map.of());
        unreliableClearingNetwork = clearingNetwork("clearing-network-simulator-unreliable", clearingNetworkPort,
                RANDOM_NETWORK_FAULTS);
        clearingNetworkAdmin = new ClearingNetworkAdmin(clearingNetwork.baseUrl());
        int discoveryPort = freePort();
        discoveryServer = new ServiceProcess("discovery-server",
                Path.of(System.getProperty("e2e.discovery-server.jar")), WORK, discoveryPort, Map.of(
                "SERVER_PORT", String.valueOf(discoveryPort)), List.of());
        String eurekaUrl = discoveryServer.baseUrl().resolve("/eureka/").toString();
        accountServices = List.of(accountService("account-service-1", eurekaUrl),
                accountService("account-service-2", eurekaUrl));
        int transferPort = freePort();
        transferService = new ServiceProcess("transfer-service",
                Path.of(System.getProperty("e2e.transfer-service.jar")), WORK, transferPort, Map.ofEntries(
                Map.entry("SERVER_PORT", String.valueOf(transferPort)),
                Map.entry("TRANSFER_DB_URL", jdbcUrl("transfer_db")),
                Map.entry("TRANSFER_DB_PASSWORD", transferDbPassword),
                Map.entry("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers()),
                Map.entry("KEYCLOAK_ISSUER_URI", issuer()),
                Map.entry("KEYCLOAK_JWK_SET_URI", issuer() + "/protocol/openid-connect/certs"),
                Map.entry("EUREKA_URL", eurekaUrl),
                Map.entry("CLEARING_NETWORK_URL", clearingNetwork.baseUrl().toString()),
                Map.entry("NOVICEBANK_RECONCILIATION_FIRST_QUERY_DELAY", "1s"),
                Map.entry("NOVICEBANK_RECONCILIATION_MAX_QUERY_INTERVAL", "5s"),
                Map.entry("NOVICEBANK_RECONCILIATION_WINDOW", RECONCILIATION_WINDOW)), NO_TELEMETRY_EXPORT);
        int gatewayPort = freePort();
        apiGateway = new ServiceProcess("api-gateway",
                Path.of(System.getProperty("e2e.api-gateway.jar")), WORK, gatewayPort, Map.of(
                "SERVER_PORT", String.valueOf(gatewayPort),
                "KEYCLOAK_ISSUER_URI", issuer(),
                "KEYCLOAK_JWK_SET_URI", issuer() + "/protocol/openid-connect/certs",
                "GATEWAY_RATE_LIMIT_CAPACITY", UNLIMITED_REQUESTS,
                "GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY", UNLIMITED_REQUESTS,
                "EUREKA_URL", eurekaUrl), NO_TELEMETRY_EXPORT);
        notificationService = notificationService(eurekaUrl);
        transferCircuitBreakers = new CircuitBreakers(transferService);
        Runtime.getRuntime().addShutdownHook(new Thread(this::stopServices));
        clearingNetwork.start();
        discoveryServer.start();
        registry = new ServiceRegistry(discoveryServer.baseUrl());
        startAccountServices();
        transferService.start();
        notificationService.start();
        apiGateway.start();
        await().atMost(REGISTRATION_TIMEOUT).until(() -> registry.isUp(TRANSFER_SERVICE, transferService)
                && registry.isUp(API_GATEWAY, apiGateway));
        pause(CLIENT_REGISTRY_REFRESH);
        started = true;
    }

    public synchronized void startAccountServices() {
        List<ServiceProcess> stopped = accountServices.stream().filter(service -> !service.isRunning()).toList();
        if (stopped.isEmpty()) {
            return;
        }
        Instant restartedAt = Instant.now();
        stopped.forEach(ServiceProcess::start);
        await().atMost(REGISTRATION_TIMEOUT).until(() -> stopped.stream()
                .allMatch(service -> registry.isUpSince(ACCOUNT_SERVICE, service, restartedAt)));
        if (transferService.isRunning()) {
            pause(CLIENT_REGISTRY_REFRESH);
            await().atMost(CIRCUIT_RECOVERY_TIMEOUT).until(() -> !"OPEN".equals(
                    transferCircuitBreakers.state(CircuitBreakers.ACCOUNT_SERVICE)));
        }
    }

    public synchronized void startTransferService() {
        if (transferService.isRunning()) {
            return;
        }
        Instant restartedAt = Instant.now();
        transferService.start();
        await().atMost(REGISTRATION_TIMEOUT)
                .until(() -> registry.isUpSince(TRANSFER_SERVICE, transferService, restartedAt));
        pause(CLIENT_REGISTRY_REFRESH);
    }

    public synchronized void startNotificationService() {
        notificationService.start();
    }

    public synchronized void stopNotificationService() {
        notificationService.stop();
    }

    public synchronized void pauseMailServer() {
        if (!mailServerPaused) {
            mailpit.getDockerClient().pauseContainerCmd(mailpit.getContainerId()).exec();
            mailServerPaused = true;
        }
    }

    public synchronized void resumeMailServer() {
        if (mailServerPaused) {
            mailpit.getDockerClient().unpauseContainerCmd(mailpit.getContainerId()).exec();
            mailServerPaused = false;
        }
    }

    public Mailbox mailbox() {
        return new Mailbox(URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(MAILPIT_API_PORT)));
    }

    public Database notificationDatabase() {
        return new Database(postgres, "notification_db");
    }

    public ServiceProcess notificationService() {
        return notificationService;
    }

    public synchronized void useUnreliableClearingNetwork() {
        switchClearingNetwork(clearingNetwork, unreliableClearingNetwork);
    }

    public synchronized void restoreClearingNetwork() {
        switchClearingNetwork(unreliableClearingNetwork, clearingNetwork);
    }

    public ClearingNetworkAdmin clearingNetworkAdmin() {
        return clearingNetworkAdmin;
    }

    public Database accountDatabase() {
        return new Database(postgres, "account_db");
    }

    public Database transferDatabase() {
        return new Database(postgres, "transfer_db");
    }

    public synchronized void crashAccountServices() {
        accountServices.forEach(ServiceProcess::crash);
    }

    public ServiceProcess discoveryServer() {
        return discoveryServer;
    }

    public ServiceRegistry registry() {
        return registry;
    }

    public List<ServiceProcess> accountServices() {
        return accountServices;
    }

    public ServiceProcess apiGateway() {
        return apiGateway;
    }

    public List<ServiceProcess> services() {
        List<ServiceProcess> services = new ArrayList<>(accountServices);
        services.add(transferService);
        services.add(notificationService);
        services.add(apiGateway);
        services.add(clearingNetwork);
        services.add(unreliableClearingNetwork);
        return List.copyOf(services);
    }

    public CircuitBreakers transferCircuitBreakers() {
        return transferCircuitBreakers;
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
        return new Customer(username, demoPassword, URI.create(issuer()), apiGateway.baseUrl());
    }

    public Operator operator(String username) {
        return new Operator(username, demoPassword, URI.create(issuer()), apiGateway.baseUrl());
    }

    private void switchClearingNetwork(ServiceProcess current, ServiceProcess next) {
        if (!next.isRunning()) {
            current.stop();
            next.start();
        }
        clearingNetworkAdmin.setOutage(false);
        await().atMost(CIRCUIT_RECOVERY_TIMEOUT).until(() -> !"OPEN".equals(
                transferCircuitBreakers.state(CircuitBreakers.CLEARING_NETWORK)));
    }

    private static ServiceProcess clearingNetwork(String name, int port, Map<String, String> faults) {
        Map<String, String> environment = new HashMap<>(faults);
        environment.put("SERVER_PORT", String.valueOf(port));
        return new ServiceProcess(name, Path.of(System.getProperty("e2e.clearing-network-simulator.jar")), WORK, port,
                environment, NO_TELEMETRY_EXPORT);
    }

    private ServiceProcess accountService(String name, String eurekaUrl) {
        int port = freePort();
        return new ServiceProcess(name, Path.of(System.getProperty("e2e.account-service.jar")), WORK, port, Map.of(
                "SERVER_PORT", String.valueOf(port),
                "ACCOUNT_DB_URL", jdbcUrl("account_db"),
                "ACCOUNT_DB_PASSWORD", accountDbPassword,
                "KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers(),
                "KEYCLOAK_ISSUER_URI", issuer(),
                "KEYCLOAK_JWK_SET_URI", issuer() + "/protocol/openid-connect/certs",
                "EUREKA_URL", eurekaUrl,
                "NOVICEBANK_MAX_ACCOUNTS_PER_CUSTOMER", "100",
                "NOVICEBANK_DEMO_DEPOSITS_PER_DAY", "100"), accessLogArguments(name));
    }

    private ServiceProcess notificationService(String eurekaUrl) {
        int port = freePort();
        List<String> arguments = new ArrayList<>(NO_TELEMETRY_EXPORT);
        arguments.addAll(List.of(
                "--novicebank.notices.first-retry-delay=1s",
                "--novicebank.notices.max-retry-delay=5s"));
        return new ServiceProcess("notification-service",
                Path.of(System.getProperty("e2e.notification-service.jar")), WORK, port, Map.ofEntries(
                Map.entry("SERVER_PORT", String.valueOf(port)),
                Map.entry("NOTIFICATION_DB_URL", jdbcUrl("notification_db")),
                Map.entry("NOTIFICATION_DB_PASSWORD", notificationDbPassword),
                Map.entry("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers()),
                Map.entry("KEYCLOAK_URL", "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(8080)),
                Map.entry("NOTIFICATION_SERVICE_CLIENT_SECRET", notificationClientSecret),
                Map.entry("EUREKA_URL", eurekaUrl),
                Map.entry("MAIL_HOST", mailpit.getHost()),
                Map.entry("MAIL_PORT", String.valueOf(mailpit.getMappedPort(SMTP_PORT))),
                Map.entry("MAIL_CONNECT_TIMEOUT_MS", "2000"),
                Map.entry("MAIL_READ_TIMEOUT_MS", "2000"),
                Map.entry("MAIL_WRITE_TIMEOUT_MS", "2000")), arguments);
    }

    private static List<String> accessLogArguments(String name) {
        List<String> arguments = new ArrayList<>(NO_TELEMETRY_EXPORT);
        arguments.addAll(List.of(
                "--server.tomcat.accesslog.enabled=true",
                "--server.tomcat.accesslog.directory=" + WORK.toAbsolutePath(),
                "--server.tomcat.accesslog.prefix=" + name + "-access",
                "--server.tomcat.accesslog.suffix=.log",
                "--server.tomcat.accesslog.rotate=false",
                "--server.tomcat.accesslog.buffered=false"));
        return arguments;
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
        if (apiGateway != null) {
            apiGateway.stop();
        }
        if (transferService != null) {
            transferService.stop();
        }
        if (notificationService != null) {
            notificationService.stop();
        }
        if (accountServices != null) {
            accountServices.forEach(ServiceProcess::stop);
        }
        if (discoveryServer != null) {
            discoveryServer.stop();
        }
        if (clearingNetwork != null) {
            clearingNetwork.stop();
            unreliableClearingNetwork.stop();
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
            try (Stream<Path> files = Files.list(WORK)) {
                for (Path log : files.filter(file -> file.getFileName().toString().endsWith(".log")).toList()) {
                    Files.delete(log);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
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
