package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.OperatorId;
import com.novicebank.transfer.domain.transfer.ResolutionDecision;
import com.novicebank.transfer.domain.transfer.TransferId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

public record ResolutionAuditEvent(
        TransferId transferId,
        OperatorId operator,
        ResolutionDecision decision,
        @Nullable String networkAnswer,
        ResolutionOutcome outcome,
        Instant occurredAt) {

    public ResolutionAuditEvent {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
