package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record PostInternalTransferCommand(
        UUID messageId,
        UUID transferId,
        OwnerId initiator,
        AccountId sourceAccountId,
        AccountNumber destinationAccountNumber,
        BigDecimal amount,
        String currency,
        @Nullable String description) implements LedgerCommand {

    public PostInternalTransferCommand {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(initiator, "initiator");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(destinationAccountNumber, "destinationAccountNumber");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }
}
