package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record ReserveFundsCommand(
        UUID messageId,
        UUID transferId,
        OwnerId initiator,
        AccountId sourceAccountId,
        BigDecimal amount,
        String currency) implements LedgerCommand {

    public ReserveFundsCommand {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(initiator, "initiator");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }
}
