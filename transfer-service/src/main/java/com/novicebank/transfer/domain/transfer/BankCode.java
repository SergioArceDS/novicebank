package com.novicebank.transfer.domain.transfer;

import java.util.Objects;
import java.util.regex.Pattern;

public record BankCode(String value) {

    private static final Pattern BIC8 = Pattern.compile("[A-Z]{6}[A-Z0-9]{2}");

    public static final BankCode NOVICEBANK = new BankCode("NOVBNK01");

    public BankCode {
        Objects.requireNonNull(value, "value");
        if (!BIC8.matcher(value).matches()) {
            throw new IllegalArgumentException("A bank code must be an 8-character BIC");
        }
    }

    public boolean isNoviceBank() {
        return equals(NOVICEBANK);
    }
}
