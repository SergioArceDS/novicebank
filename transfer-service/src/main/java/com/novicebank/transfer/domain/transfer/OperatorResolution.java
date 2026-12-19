package com.novicebank.transfer.domain.transfer;

import java.time.Instant;
import java.util.Objects;

public record OperatorResolution(OperatorId operator, ResolutionDecision decision, String note, Instant resolvedAt) {

    public static final int MIN_NOTE_LENGTH = 10;
    public static final int MAX_NOTE_LENGTH = 500;

    public OperatorResolution {
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(note, "note");
        Objects.requireNonNull(resolvedAt, "resolvedAt");
        if (note.isBlank() || note.length() < MIN_NOTE_LENGTH || note.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("A resolution note must have between " + MIN_NOTE_LENGTH + " and "
                    + MAX_NOTE_LENGTH + " characters");
        }
    }
}
