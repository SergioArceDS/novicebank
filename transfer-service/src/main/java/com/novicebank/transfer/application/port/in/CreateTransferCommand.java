package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.AccountNumber;
import com.novicebank.transfer.domain.transfer.CustomerId;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record CreateTransferCommand(
        IdempotencyKey idempotencyKey,
        CustomerId initiator,
        UUID sourceAccountId,
        AccountNumber destinationAccountNumber,
        BigDecimal amount,
        String currency,
        @Nullable String description) implements IdempotentCommand {

    public CreateTransferCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(initiator, "initiator");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(destinationAccountNumber, "destinationAccountNumber");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }

    @Override
    public CustomerId owner() {
        return initiator;
    }

    @Override
    public String fingerprint() {
        return String.join("|", sourceAccountId.toString(), destinationAccountNumber.value(),
                amount.stripTrailingZeros().toPlainString(), currency, description == null ? "" : description);
    }
}
