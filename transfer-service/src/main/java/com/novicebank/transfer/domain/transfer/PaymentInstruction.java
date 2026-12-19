package com.novicebank.transfer.domain.transfer;

import java.time.Instant;
import java.util.Objects;

public record PaymentInstruction(TransferId transferId, ExternalAccountNumber beneficiaryAccountNumber,
                                 Instant createdAt) {

    public PaymentInstruction {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(beneficiaryAccountNumber, "beneficiaryAccountNumber");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
