package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferDestination;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record CreateTransferCommand(
        IdempotencyKey idempotencyKey,
        CustomerId initiator,
        UUID sourceAccountId,
        TransferDestination destination,
        BigDecimal amount,
        String currency,
        @Nullable String description) implements IdempotentCommand {

    public CreateTransferCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(initiator, "initiator");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }

    @Override
    public String ownerId() {
        return initiator.value();
    }

    @Override
    public String fingerprint() {
        return String.join("|", sourceAccountId.toString(), destinationFingerprint(),
                amount.stripTrailingZeros().toPlainString(), currency, description == null ? "" : description);
    }

    private String destinationFingerprint() {
        return switch (destination) {
            case TransferDestination.Internal internal -> internal.accountNumber().value();
            case TransferDestination.Interbank interbank -> String.join("|", interbank.type().name(),
                    interbank.bankCode().value(), interbank.accountNumber().value());
        };
    }
}
