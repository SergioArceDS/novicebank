package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;

import java.math.BigDecimal;
import java.util.Objects;

public record MakeDemoDepositCommand(
        IdempotencyKey idempotencyKey,
        OwnerId owner,
        AccountId accountId,
        BigDecimal amount,
        String currency) implements IdempotentCommand {

    public MakeDemoDepositCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }

    @Override
    public String fingerprint() {
        return "account=" + accountId.value()
                + ";amount=" + amount.stripTrailingZeros().toPlainString()
                + ";currency=" + currency;
    }
}
