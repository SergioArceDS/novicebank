package com.novicebank.transfer.domain.transfer;

import com.novicebank.transfer.domain.shared.DomainException;

import java.math.BigDecimal;

public class TransferAmountLimitExceededException extends DomainException {

    public TransferAmountLimitExceededException(BigDecimal maxAmount) {
        super("TRANSFER_AMOUNT_LIMIT_EXCEEDED", "A transfer cannot exceed " + maxAmount.toPlainString() + ".");
    }
}
