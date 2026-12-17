package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.transfer.TransferRejectionReason;
import org.jspecify.annotations.Nullable;

public record TransferEligibility(boolean eligible, @Nullable TransferRejectionReason reason) {

    public TransferEligibility {
        if (eligible == (reason != null)) {
            throw new IllegalArgumentException("Only an ineligible transfer has a rejection reason");
        }
    }

    public static TransferEligibility granted() {
        return new TransferEligibility(true, null);
    }

    public static TransferEligibility rejected(TransferRejectionReason reason) {
        return new TransferEligibility(false, reason);
    }
}
