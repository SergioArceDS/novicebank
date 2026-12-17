package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;

import java.math.BigDecimal;
import java.util.Objects;

public record TransferEligibilityRequest(
        OwnerId owner,
        AccountId sourceAccountId,
        AccountNumber destinationAccountNumber,
        BigDecimal amount,
        String currency) {

    public TransferEligibilityRequest {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        Objects.requireNonNull(destinationAccountNumber, "destinationAccountNumber");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }
}
