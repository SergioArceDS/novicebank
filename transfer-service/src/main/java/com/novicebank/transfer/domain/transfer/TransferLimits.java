package com.novicebank.transfer.domain.transfer;

import java.math.BigDecimal;
import java.util.Objects;

public final class TransferLimits {

    private final BigDecimal maxAmount;

    public TransferLimits(BigDecimal maxAmount) {
        Objects.requireNonNull(maxAmount, "maxAmount");
        if (maxAmount.signum() <= 0) {
            throw new IllegalArgumentException("The maximum transfer amount must be positive");
        }
        this.maxAmount = maxAmount;
    }

    public void ensureAllowed(BigDecimal amount) {
        if (amount.compareTo(maxAmount) > 0) {
            throw new TransferAmountLimitExceededException(maxAmount);
        }
    }
}
