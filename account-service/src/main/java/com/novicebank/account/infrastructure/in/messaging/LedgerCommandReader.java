package com.novicebank.account.infrastructure.in.messaging;

import com.novicebank.account.application.port.in.CaptureFundsCommand;
import com.novicebank.account.application.port.in.LedgerCommand;
import com.novicebank.account.application.port.in.PostInternalTransferCommand;
import com.novicebank.account.application.port.in.ReleaseFundsCommand;
import com.novicebank.account.application.port.in.ReserveFundsCommand;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;
import com.novicebank.account.domain.ledger.Counterparty;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
class LedgerCommandReader {

    static final String POST_INTERNAL_TRANSFER = "PostInternalTransfer";
    static final String RESERVE_FUNDS = "ReserveFunds";
    static final String CAPTURE_FUNDS = "CaptureFunds";
    static final String RELEASE_FUNDS = "ReleaseFunds";
    static final int MAX_DESCRIPTION_LENGTH = 140;

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final int AMOUNT_DECIMALS = 2;
    private static final int SCHEMA_VERSION = 1;

    private final JsonMapper jsonMapper;

    LedgerCommandReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    LedgerCommand read(@Nullable String value) {
        JsonNode envelope = parse(value);
        String type = text(envelope, "type");
        if (envelope.path("schemaVersion").asInt(-1) != SCHEMA_VERSION) {
            throw new MalformedMessageException("Unsupported schema version for " + type);
        }
        UUID messageId = uuid(envelope, "messageId");
        JsonNode payload = envelope.path("payload");
        return switch (type) {
            case POST_INTERNAL_TRANSFER -> postInternalTransfer(messageId, payload);
            case RESERVE_FUNDS -> reserveFunds(messageId, payload);
            case CAPTURE_FUNDS -> captureFunds(messageId, payload);
            case RELEASE_FUNDS -> new ReleaseFundsCommand(messageId, uuid(payload, "transferId"));
            default -> throw new MalformedMessageException("Unsupported command type " + type);
        };
    }

    private static PostInternalTransferCommand postInternalTransfer(UUID messageId, JsonNode payload) {
        return new PostInternalTransferCommand(
                messageId,
                uuid(payload, "transferId"),
                new OwnerId(text(payload, "initiatorId")),
                new AccountId(uuid(payload, "sourceAccountId")),
                accountNumber(payload),
                amount(payload),
                currency(payload),
                description(payload));
    }

    private static ReserveFundsCommand reserveFunds(UUID messageId, JsonNode payload) {
        return new ReserveFundsCommand(
                messageId,
                uuid(payload, "transferId"),
                new OwnerId(text(payload, "initiatorId")),
                new AccountId(uuid(payload, "sourceAccountId")),
                amount(payload),
                currency(payload));
    }

    private static CaptureFundsCommand captureFunds(UUID messageId, JsonNode payload) {
        return new CaptureFundsCommand(
                messageId,
                uuid(payload, "transferId"),
                description(payload),
                counterparty(payload));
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

    private static AccountNumber accountNumber(JsonNode payload) {
        try {
            return new AccountNumber(text(payload, "destinationAccountNumber"));
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException("Field destinationAccountNumber is not a valid account number");
        }
    }

    private static Counterparty.External counterparty(JsonNode payload) {
        try {
            return new Counterparty.External(text(payload, "counterpartyBankCode"),
                    text(payload, "counterpartyAccountNumberMasked"));
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException("The counterparty is not a valid bank code and masked account number");
        }
    }

    private static BigDecimal amount(JsonNode payload) {
        BigDecimal amount;
        try {
            amount = new BigDecimal(text(payload, "amount"));
        } catch (NumberFormatException e) {
            throw new MalformedMessageException("Field amount is not a decimal number");
        }
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > AMOUNT_DECIMALS) {
            throw new MalformedMessageException("Field amount must be positive with at most two decimals");
        }
        return amount;
    }

    private static String currency(JsonNode payload) {
        String currency = text(payload, "currency");
        if (!CURRENCY.matcher(currency).matches()) {
            throw new MalformedMessageException("Field currency is not an ISO 4217 code");
        }
        return currency;
    }

    private static @Nullable String description(JsonNode payload) {
        JsonNode value = payload.path("description");
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isString() || value.asString().length() > MAX_DESCRIPTION_LENGTH) {
            throw new MalformedMessageException("Field description must be text of at most 140 characters");
        }
        return value.asString();
    }
}
