package com.novicebank.transfer.domain.transfer;

import java.util.Objects;

public record AccountNumber(String value) {

    private static final int LENGTH = 12;
    private static final int VISIBLE_DIGITS = 4;

    public AccountNumber {
        Objects.requireNonNull(value, "value");
        if (value.length() != LENGTH || !value.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Account number must have exactly " + LENGTH + " digits");
        }
        if (!hasValidCheckDigit(value)) {
            throw new IllegalArgumentException("Account number has an invalid check digit");
        }
    }

    public String masked() {
        return "*".repeat(LENGTH - VISIBLE_DIGITS) + value.substring(LENGTH - VISIBLE_DIGITS);
    }

    @Override
    public String toString() {
        return masked();
    }

    private static boolean hasValidCheckDigit(String digits) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}
