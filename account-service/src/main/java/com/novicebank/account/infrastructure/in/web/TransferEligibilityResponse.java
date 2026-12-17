package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.TransferEligibility;
import org.jspecify.annotations.Nullable;

record TransferEligibilityResponse(boolean eligible, @Nullable String reason) {

    static TransferEligibilityResponse from(TransferEligibility eligibility) {
        return new TransferEligibilityResponse(eligibility.eligible(),
                eligibility.reason() == null ? null : eligibility.reason().name());
    }
}
