package com.novicebank.transfer.application.port.out;

import org.jspecify.annotations.Nullable;

public record EligibilityResult(Outcome outcome, @Nullable String reason) {

    public enum Outcome {
        ELIGIBLE,
        REJECTED,
        UNAVAILABLE
    }

    public EligibilityResult {
        if ((outcome == Outcome.REJECTED) != (reason != null)) {
            throw new IllegalArgumentException("Only a rejected result carries a reason");
        }
    }

    public static EligibilityResult eligible() {
        return new EligibilityResult(Outcome.ELIGIBLE, null);
    }

    public static EligibilityResult rejected(String reason) {
        return new EligibilityResult(Outcome.REJECTED, reason);
    }

    public static EligibilityResult unavailable() {
        return new EligibilityResult(Outcome.UNAVAILABLE, null);
    }
}
