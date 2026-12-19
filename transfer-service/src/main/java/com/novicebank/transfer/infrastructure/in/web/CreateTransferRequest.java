package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.domain.transfer.AccountNumber;
import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.ExternalAccountNumber;
import com.novicebank.transfer.domain.transfer.TransferDestination;
import com.novicebank.transfer.domain.transfer.TransferType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@ConsistentDestination
record CreateTransferRequest(
        @Nullable @Pattern(regexp = "INTERNAL|INTERBANK", message = "must be INTERNAL or INTERBANK") String type,
        @NotNull UUID sourceAccountId,
        @Nullable String destinationBankCode,
        @NotNull String destinationAccountNumber,
        @NotNull @Positive @Digits(integer = 15, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 currency code") String currency,
        @Nullable @Size(max = 140) String description) {

    TransferType transferType() {
        return type == null ? TransferType.INTERNAL : TransferType.valueOf(type);
    }

    TransferDestination destination() {
        String accountNumber = Objects.requireNonNull(destinationAccountNumber, "destinationAccountNumber");
        return switch (transferType()) {
            case INTERNAL -> new TransferDestination.Internal(new AccountNumber(accountNumber));
            case INTERBANK -> new TransferDestination.Interbank(
                    new BankCode(Objects.requireNonNull(destinationBankCode, "destinationBankCode")),
                    new ExternalAccountNumber(accountNumber));
        };
    }
}
