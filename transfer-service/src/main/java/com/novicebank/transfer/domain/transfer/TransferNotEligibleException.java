package com.novicebank.transfer.domain.transfer;

import com.novicebank.transfer.domain.shared.DomainException;

public class TransferNotEligibleException extends DomainException {

    public TransferNotEligibleException(String reason) {
        super(reason, "The transfer did not pass the eligibility check.");
    }
}
