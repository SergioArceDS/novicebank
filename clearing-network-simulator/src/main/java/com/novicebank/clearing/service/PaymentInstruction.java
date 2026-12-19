package com.novicebank.clearing.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

public record PaymentInstruction(UUID reference, String originBankCode, String beneficiaryBankCode,
                                 String beneficiaryAccountNumber, BigDecimal amount, String currency) {

    private static final int AMOUNT_SCALE = 2;

    public PaymentInstruction {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(originBankCode, "originBankCode");
        Objects.requireNonNull(beneficiaryBankCode, "beneficiaryBankCode");
        Objects.requireNonNull(beneficiaryAccountNumber, "beneficiaryAccountNumber");
        Objects.requireNonNull(currency, "currency");
        amount = Objects.requireNonNull(amount, "amount").setScale(AMOUNT_SCALE, RoundingMode.UNNECESSARY);
    }

    public String maskedAccountNumber() {
        int visible = 4;
        int hidden = beneficiaryAccountNumber.length() - visible;
        return "*".repeat(hidden) + beneficiaryAccountNumber.substring(hidden);
    }
}
