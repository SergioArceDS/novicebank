package com.novicebank.transfer.infrastructure.out.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Component
class OutboxWriter {

    static final int SCHEMA_VERSION = 1;

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final TraceContext traceContext;
    private final Clock clock;

    OutboxWriter(JdbcClient jdbc, JsonMapper jsonMapper, TraceContext traceContext, Clock clock) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.traceContext = traceContext;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void enqueue(String topic, String type, UUID transferId, Object payload) {
        UUID messageId = UUID.randomUUID();
        Instant now = clock.instant();
        String envelope = jsonMapper.writeValueAsString(
                new MessageEnvelope(messageId, type, SCHEMA_VERSION, now, payload));
        jdbc.sql("""
                        INSERT INTO outbox_message (id, topic, message_key, type, payload, traceparent, created_at)
                        VALUES (:id, :topic, :key, :type, CAST(:payload AS jsonb), :traceparent, :createdAt)
                        """)
                .param("id", messageId)
                .param("topic", topic)
                .param("key", transferId.toString())
                .param("type", type)
                .param("payload", envelope)
                .param("traceparent", traceContext.currentTraceparent())
                .param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
    }
}
