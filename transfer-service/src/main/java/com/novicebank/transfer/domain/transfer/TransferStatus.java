package com.novicebank.transfer.domain.transfer;

public enum TransferStatus {
    PENDING,
    COMPLETED,
    REJECTED;

    public boolean isFinal() {
        return this != PENDING;
    }
}
