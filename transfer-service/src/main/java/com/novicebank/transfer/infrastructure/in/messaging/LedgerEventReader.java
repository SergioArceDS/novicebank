package com.novicebank.transfer.infrastructure.in.messaging;

import com.novicebank.transfer.application.port.in.LedgerOutcome;
import com.novicebank.transfer.domain.transfer.CreditedAccount;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@Component
class LedgerEventReader {

    static final String INTERNAL_TRANSFER_POSTED = "InternalTransferPosted";
    static final String LEDGER_COMMAND_REJECTED = "LedgerCommandRejected";
    static final String FUNDS_RESERVED = "FundsReserved";
    static final String FUNDS_CAPTURED = "FundsCaptured";
    static final String FUNDS_RELEASED = "FundsReleased";

    private final JsonMapper jsonMapper;

    LedgerEventReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    LedgerOutcome read(@Nullable String value) {
        JsonNode envelope = parse(value);
        String type = text(envelope, "type");
        if (envelope.path("schemaVersion").asInt(-1) != 1) {
            throw new MalformedMessageException("Unsupported schema version for " + type);
        }
        UUID messageId = uuid(envelope, "messageId");
        Instant occurredAt = instant(envelope);
        JsonNode payload = envelope.path("payload");
        TransferId transferId = new TransferId(uuid(payload, "transferId"));
        return switch (type) {
            case INTERNAL_TRANSFER_POSTED -> LedgerOutcome.posted(messageId, transferId, creditedAccount(payload),
                    occurredAt);
            case LEDGER_COMMAND_REJECTED -> LedgerOutcome.rejected(messageId, transferId, reason(payload),
                    occurredAt);
            case FUNDS_RESERVED -> LedgerOutcome.of(messageId, LedgerOutcome.Kind.FUNDS_RESERVED, transferId,
                    occurredAt);
            case FUNDS_CAPTURED -> LedgerOutcome.of(messageId, LedgerOutcome.Kind.FUNDS_CAPTURED, transferId,
                    occurredAt);
            case FUNDS_RELEASED -> LedgerOutcome.of(messageId, LedgerOutcome.Kind.FUNDS_RELEASED, transferId,
                    occurredAt);
            default -> throw new MalformedMessageException("Unsupported event type " + type);
        };
    }

    private JsonNode parse(@Nullable String value) {
        if (value == null) {
            throw new MalformedMessageException("The message has no value");
        }
        try {
            JsonNode node = jsonMapper.readTree(value);
            if (!node.isObject()) {
                throw new MalformedMessageException("The message is not a JSON object");
            }
            return node;
        } catch (JacksonException e) {
            throw new MalformedMessageException("The message is not valid JSON");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isString() || value.asString().isBlank()) {
            throw new MalformedMessageException("Missing field " + field);
        }
        return value.asString();
    }

    private static UUID uuid(JsonNode node, String field) {
        try {
            return UUID.fromString(text(node, field));
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException("Field " + field + " is not a UUID");
        }
    }

    private static Instant instant(JsonNode envelope) {
        try {
            return Instant.parse(text(envelope, "occurredAt"));
        } catch (DateTimeParseException e) {
            throw new MalformedMessageException("Field occurredAt is not an ISO-8601 instant");
        }
    }

    private static CreditedAccount creditedAccount(JsonNode payload) {
        UUID accountId = uuid(payload, "destinationAccountId");
        String owner = text(payload, "destinationOwnerId");
        if (owner.length() > CustomerId.MAX_LENGTH) {
            throw new MalformedMessageException("Field destinationOwnerId is too long");
        }
        return new CreditedAccount(accountId, new CustomerId(owner));
    }

    private static String reason(JsonNode payload) {
        String reason = text(payload, "reason");
        if (reason.length() > Transfer.MAX_REJECTION_REASON_LENGTH) {
            throw new MalformedMessageException("Field reason is too long");
        }
        return reason;
    }
}
