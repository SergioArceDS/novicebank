package com.novicebank.account.application.port.in;

import java.util.Objects;
import java.util.UUID;

public record ReleaseFundsCommand(UUID messageId, UUID transferId) implements LedgerCommand {

    public ReleaseFundsCommand {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(transferId, "transferId");
    }
}
