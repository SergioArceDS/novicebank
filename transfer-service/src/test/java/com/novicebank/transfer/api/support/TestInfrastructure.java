package com.novicebank.transfer.api.support;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestInfrastructure {

    public static final String LEDGER_COMMANDS = "ledger.commands.v1";
    public static final String LEDGER_EVENTS = "ledger.events.v1";
    public static final String LEDGER_EVENTS_DLT = "ledger.events.v1-dlt";
    public static final String TRANSFER_EVENTS = "transfer.events.v1";

    private static final int PARTITIONS = 3;

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18.7-alpine"));

    private static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.4.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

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

    @Bean
    KafkaAdmin.NewTopics ledgerTopics() {
        return new KafkaAdmin.NewTopics(
                topic(LEDGER_COMMANDS),
                topic(LEDGER_EVENTS),
                topic(LEDGER_EVENTS_DLT),
                topic(TRANSFER_EVENTS));
    }

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock();
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).replicas(1).build();
    }
}
