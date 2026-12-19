package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.OperatorId;
import com.novicebank.transfer.domain.transfer.ResolutionDecision;
import com.novicebank.transfer.domain.transfer.TransferId;

import java.util.Objects;

public record ResolveManualReviewCommand(
        IdempotencyKey idempotencyKey,
        OperatorId operator,
        TransferId transferId,
        ResolutionDecision decision,
        String note) implements IdempotentCommand {

    public ResolveManualReviewCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(note, "note");
    }

    @Override
    public String ownerId() {
        return operator.value();
    }

    @Override
    public String fingerprint() {
        return String.join("|", transferId.value().toString(), decision.name(), note);
    }
}
