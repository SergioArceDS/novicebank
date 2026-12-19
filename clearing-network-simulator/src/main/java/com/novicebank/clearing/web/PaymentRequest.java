package com.novicebank.clearing.web;

import com.novicebank.clearing.service.PaymentInstruction;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.util.UUID;

record PaymentRequest(
        @NotNull UUID reference,
        @NotNull @Pattern(regexp = BIC8, message = BIC8_MESSAGE) String originBankCode,
        @NotNull @Pattern(regexp = BIC8, message = BIC8_MESSAGE) String beneficiaryBankCode,
        @NotNull @Pattern(regexp = "^[0-9]{6,20}$", message = "must have between 6 and 20 digits")
        String beneficiaryAccountNumber,
        @NotNull @Pattern(regexp = "^(?=.*[1-9])[0-9]{1,15}(\\.[0-9]{1,2})?$",
                message = "must be a positive amount with at most two decimals") String amount,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be an ISO 4217 code") String currency) {

    static final String BIC8 = "^[A-Z]{6}[A-Z0-9]{2}$";
    static final String BIC8_MESSAGE = "must be an 8-character BIC";

    PaymentInstruction toInstruction() {
        return new PaymentInstruction(reference, originBankCode, beneficiaryBankCode, beneficiaryAccountNumber,
                new BigDecimal(amount), currency);
    }
}
