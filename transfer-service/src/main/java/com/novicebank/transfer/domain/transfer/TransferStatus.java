package com.novicebank.transfer.domain.transfer;

public enum TransferStatus {
    PENDING,
    FUNDS_RESERVED,
    CAPTURING,
    RELEASING,
    CONFIRMATION_UNKNOWN,
    MANUAL_REVIEW,
    COMPLETED,
    REJECTED;

    public boolean isFinal() {
        return this == COMPLETED || this == REJECTED;
    }

    public boolean advancesOnItsOwn() {
        return this == PENDING || this == FUNDS_RESERVED || this == CAPTURING || this == RELEASING;
    }
}
