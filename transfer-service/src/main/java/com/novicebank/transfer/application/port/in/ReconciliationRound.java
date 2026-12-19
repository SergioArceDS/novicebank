package com.novicebank.transfer.application.port.in;

import java.util.List;
import java.util.UUID;

public record ReconciliationRound(int claimed, List<UUID> escalatedToManualReview) {

    public ReconciliationRound {
        escalatedToManualReview = List.copyOf(escalatedToManualReview);
    }
}
