package com.novicebank.transfer.application.port.in;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ManualReviewPosition(Instant manualReviewSince, UUID transferId) {

    public ManualReviewPosition {
        Objects.requireNonNull(manualReviewSince, "manualReviewSince");
        Objects.requireNonNull(transferId, "transferId");
    }

    public static ManualReviewPosition of(ManualReviewView review) {
        return new ManualReviewPosition(review.manualReviewSince(), review.transferId());
    }
}
