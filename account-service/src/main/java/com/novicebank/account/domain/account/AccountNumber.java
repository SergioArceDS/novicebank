package com.novicebank.account.domain.account;

import java.util.Objects;
import java.util.random.RandomGenerator;

public record AccountNumber(String value) {

    private static final int LENGTH = 12;
    private static final int VISIBLE_DIGITS = 4;

    public AccountNumber {
        Objects.requireNonNull(value, "value");
        if (value.length() != LENGTH || !value.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Account number must have exactly " + LENGTH + " digits");
        }
        if (luhnSum(value, false) % 10 != 0) {
            throw new IllegalArgumentException("Account number has an invalid check digit");
        }
    }

    public static AccountNumber random(RandomGenerator random) {
        StringBuilder payload = new StringBuilder(LENGTH);
        payload.append(random.nextInt(1, 10));
        for (int i = 1; i < LENGTH - 1; i++) {
            payload.append(random.nextInt(10));
        }
        int checkDigit = (10 - luhnSum(payload, true) % 10) % 10;
        return new AccountNumber(payload.append(checkDigit).toString());
    }

    public String masked() {
        return "*".repeat(LENGTH - VISIBLE_DIGITS) + value.substring(LENGTH - VISIBLE_DIGITS);
    }

    @Override
    public String toString() {
        return masked();
    }

    private static int luhnSum(CharSequence digits, boolean doubleRightmost) {
        int sum = 0;
        boolean doubleIt = doubleRightmost;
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
        return sum;
    }
}
