package com.novicebank.transfer.domain.transfer;

import com.novicebank.transfer.domain.shared.ConflictException;

public class TransferNotInManualReviewException extends ConflictException {

    public TransferNotInManualReviewException() {
        super("TRANSFER_NOT_IN_MANUAL_REVIEW", "The transfer is not under manual review.");
    }
}
