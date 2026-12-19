package com.novicebank.account.infrastructure.out.messaging;

import com.novicebank.account.application.port.out.FundsCapturedEvent;
import com.novicebank.account.application.port.out.FundsReleasedEvent;
import com.novicebank.account.application.port.out.FundsReservedEvent;
import com.novicebank.account.application.port.out.InternalTransferPostedEvent;
import com.novicebank.account.application.port.out.LedgerCommandRejectedEvent;
import com.novicebank.account.application.port.out.LedgerEvents;
import com.novicebank.account.infrastructure.config.MessagingProperties;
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
class OutboxLedgerEvents implements LedgerEvents {

    static final String INTERNAL_TRANSFER_POSTED = "InternalTransferPosted";
    static final String FUNDS_RESERVED = "FundsReserved";
    static final String FUNDS_CAPTURED = "FundsCaptured";
    static final String FUNDS_RELEASED = "FundsReleased";
    static final String LEDGER_COMMAND_REJECTED = "LedgerCommandRejected";
    static final int SCHEMA_VERSION = 1;

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final TraceContext traceContext;
    private final MessagingProperties properties;
    private final Clock clock;

    OutboxLedgerEvents(JdbcClient jdbc, JsonMapper jsonMapper, TraceContext traceContext,
                       MessagingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.traceContext = traceContext;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void internalTransferPosted(InternalTransferPostedEvent event) {
        enqueue(event.transferId(), INTERNAL_TRANSFER_POSTED, event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void fundsReserved(FundsReservedEvent event) {
        enqueue(event.transferId(), FUNDS_RESERVED, event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void fundsCaptured(FundsCapturedEvent event) {
        enqueue(event.transferId(), FUNDS_CAPTURED, event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void fundsReleased(FundsReleasedEvent event) {
        enqueue(event.transferId(), FUNDS_RELEASED, event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void ledgerCommandRejected(LedgerCommandRejectedEvent event) {
        enqueue(event.transferId(), LEDGER_COMMAND_REJECTED, event);
    }

    private void enqueue(UUID transferId, String type, Object payload) {
        UUID messageId = UUID.randomUUID();
        Instant now = clock.instant();
        String envelope = jsonMapper.writeValueAsString(
                new MessageEnvelope(messageId, type, SCHEMA_VERSION, now, payload));
        jdbc.sql("""
                        INSERT INTO outbox_message (id, topic, message_key, type, payload, traceparent, created_at)
                        VALUES (:id, :topic, :key, :type, CAST(:payload AS jsonb), :traceparent, :createdAt)
                        """)
                .param("id", messageId)
                .param("topic", properties.ledgerEventsTopic())
                .param("key", transferId.toString())
                .param("type", type)
                .param("payload", envelope)
                .param("traceparent", traceContext.currentTraceparent())
                .param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
    }
}
