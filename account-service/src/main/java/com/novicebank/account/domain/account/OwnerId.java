package com.novicebank.account.domain.account;

import java.util.Objects;

public record OwnerId(String value) {

    private static final int MAX_LENGTH = 255;

    public OwnerId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Owner id must have between 1 and " + MAX_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
