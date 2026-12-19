package com.novicebank.transfer.domain.transfer;

import java.util.Objects;

public record OperatorId(String value) {

    private static final int MAX_LENGTH = 255;

    public OperatorId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Operator id must have between 1 and " + MAX_LENGTH + " characters");
        }
    }
}
