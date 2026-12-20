package com.novicebank.notification.support;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestInfrastructure {

    public static final String TRANSFER_EVENTS = "transfer.events.v1";
    public static final String TRANSFER_EVENTS_DLT = "transfer.events.v1-dlt";

    private static final int PARTITIONS = 3;
    private static final int SMTP_PORT = 1025;
    private static final int MAILPIT_API_PORT = 8025;

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18.7-alpine"));

    private static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.4.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    private static final GenericContainer<?> MAILPIT =
            new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.35.1"))
                    .withExposedPorts(SMTP_PORT, MAILPIT_API_PORT)
                    .waitingFor(Wait.forHttp("/api/v1/info").forPort(MAILPIT_API_PORT));

    private static final KeycloakStub KEYCLOAK = new KeycloakStub();

    @Bean(destroyMethod = "")
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return POSTGRES;
    }

    @Bean(destroyMethod = "")
    @ServiceConnection
    KafkaContainer kafka() {
        return KAFKA;
    }

    @Bean(destroyMethod = "")
    KeycloakStub keycloakStub() {
        return KEYCLOAK;
    }

    @Bean
    Mailpit mailpit() {
        startMailServer();
        return new Mailpit("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(MAILPIT_API_PORT));
    }

    @Bean
    DynamicPropertyRegistrar externalServices() {
        return registry -> {
            startMailServer();
            registry.add("spring.mail.host", MAILPIT::getHost);
            registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(SMTP_PORT));
            registry.add("novicebank.keycloak.base-url", KEYCLOAK::baseUrl);
            registry.add("novicebank.keycloak.client-secret", () -> KeycloakStub.CLIENT_SECRET);
        };
    }

    @Bean
    KafkaAdmin.NewTopics transferTopics() {
        return new KafkaAdmin.NewTopics(topic(TRANSFER_EVENTS), topic(TRANSFER_EVENTS_DLT));
    }

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock();
    }

    public static void pauseMailServer() {
        MAILPIT.getDockerClient().pauseContainerCmd(MAILPIT.getContainerId()).exec();
    }

    public static void resumeMailServer() {
        MAILPIT.getDockerClient().unpauseContainerCmd(MAILPIT.getContainerId()).exec();
    }

    private static synchronized void startMailServer() {
        if (!MAILPIT.isRunning()) {
            MAILPIT.start();
        }
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).replicas(1).build();
    }
}
