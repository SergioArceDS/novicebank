package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.domain.transfer.OperatorResolution;
import com.novicebank.transfer.domain.transfer.ResolutionDecision;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Objects;

record ResolveManualReviewRequest(
        @NotNull @Pattern(regexp = "CONFIRM|DISCARD", message = "must be CONFIRM or DISCARD") String decision,
        @NotBlank @Size(min = OperatorResolution.MIN_NOTE_LENGTH, max = OperatorResolution.MAX_NOTE_LENGTH)
        String note) {

    ResolutionDecision resolutionDecision() {
        return ResolutionDecision.valueOf(Objects.requireNonNull(decision, "decision"));
    }
}
