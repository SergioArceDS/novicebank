package com.novicebank.transfer.infrastructure.out.messaging;

import com.novicebank.transfer.application.port.out.FundsCaptureRequest;
import com.novicebank.transfer.application.port.out.FundsReservationRequest;
import com.novicebank.transfer.application.port.out.InternalTransferPostingRequest;
import com.novicebank.transfer.application.port.out.LedgerCommands;
import com.novicebank.transfer.infrastructure.config.MessagingProperties;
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
class OutboxLedgerCommands implements LedgerCommands {

    static final String POST_INTERNAL_TRANSFER = "PostInternalTransfer";
    static final String RESERVE_FUNDS = "ReserveFunds";
    static final String CAPTURE_FUNDS = "CaptureFunds";
    static final String RELEASE_FUNDS = "ReleaseFunds";
    static final int SCHEMA_VERSION = 1;

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final TraceContext traceContext;
    private final MessagingProperties properties;
    private final Clock clock;

    OutboxLedgerCommands(JdbcClient jdbc, JsonMapper jsonMapper, TraceContext traceContext,
                         MessagingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.traceContext = traceContext;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void postInternalTransfer(InternalTransferPostingRequest request) {
        enqueue(POST_INTERNAL_TRANSFER, request.transferId(), new PostInternalTransferPayload(
                request.transferId().toString(),
                request.initiatorId(),
                request.sourceAccountId().toString(),
                request.destinationAccountNumber().value(),
                request.amount(),
                request.currency(),
                request.description()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveFunds(FundsReservationRequest request) {
        enqueue(RESERVE_FUNDS, request.transferId(), new ReserveFundsPayload(
                request.transferId().toString(),
                request.initiatorId(),
                request.sourceAccountId().toString(),
                request.amount(),
                request.currency()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void captureFunds(FundsCaptureRequest request) {
        enqueue(CAPTURE_FUNDS, request.transferId(), new CaptureFundsPayload(
                request.transferId().toString(),
                request.description(),
                request.counterpartyBankCode(),
                request.counterpartyAccountNumberMasked()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseFunds(UUID transferId) {
        enqueue(RELEASE_FUNDS, transferId, new ReleaseFundsPayload(transferId.toString()));
    }

    private void enqueue(String type, UUID transferId, Object payload) {
        UUID messageId = UUID.randomUUID();
        Instant now = clock.instant();
        String envelope = jsonMapper.writeValueAsString(
                new MessageEnvelope(messageId, type, SCHEMA_VERSION, now, payload));
        jdbc.sql("""
                        INSERT INTO outbox_message (id, topic, message_key, type, payload, traceparent, created_at)
                        VALUES (:id, :topic, :key, :type, CAST(:payload AS jsonb), :traceparent, :createdAt)
                        """)
                .param("id", messageId)
                .param("topic", properties.ledgerCommandsTopic())
                .param("key", transferId.toString())
                .param("type", type)
                .param("payload", envelope)
                .param("traceparent", traceContext.currentTraceparent())
                .param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
    }
}
