package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.OperatorResolution;
import com.novicebank.transfer.domain.transfer.Transfer;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ResolutionView(UUID transferId, String decision, String status, Instant resolvedAt) {

    public static ResolutionView from(Transfer transfer) {
        OperatorResolution resolution = Objects.requireNonNull(transfer.resolution(), "resolution");
        return new ResolutionView(transfer.id().value(), resolution.decision().name(), transfer.status().name(),
                resolution.resolvedAt());
    }
}
