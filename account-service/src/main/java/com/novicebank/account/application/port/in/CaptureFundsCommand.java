package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.ledger.Counterparty;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public record CaptureFundsCommand(
        UUID messageId,
        UUID transferId,
        @Nullable String description,
        Counterparty.External counterparty) implements LedgerCommand {

    public CaptureFundsCommand {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(counterparty, "counterparty");
    }
}
