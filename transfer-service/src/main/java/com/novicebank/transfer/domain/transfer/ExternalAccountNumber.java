package com.novicebank.transfer.domain.transfer;

import java.util.Objects;
import java.util.regex.Pattern;

public record ExternalAccountNumber(String value) {

    private static final Pattern DIGITS = Pattern.compile("[0-9]{6,20}");
    private static final int VISIBLE_DIGITS = 4;

    public ExternalAccountNumber {
        Objects.requireNonNull(value, "value");
        if (!DIGITS.matcher(value).matches()) {
            throw new IllegalArgumentException("An external account number must have between 6 and 20 digits");
        }
    }

    public String masked() {
        int hidden = value.length() - VISIBLE_DIGITS;
        return "*".repeat(hidden) + value.substring(hidden);
    }

    @Override
    public String toString() {
        return masked();
    }
}
