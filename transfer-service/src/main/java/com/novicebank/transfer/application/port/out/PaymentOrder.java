package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.ExternalAccountNumber;
import com.novicebank.transfer.domain.transfer.TransferId;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

public record PaymentOrder(TransferId reference, BankCode beneficiaryBankCode,
                           ExternalAccountNumber beneficiaryAccountNumber, BigDecimal amount, Currency currency,
                           @Nullable String traceparent) {

    public PaymentOrder {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(beneficiaryBankCode, "beneficiaryBankCode");
        Objects.requireNonNull(beneficiaryAccountNumber, "beneficiaryAccountNumber");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
    }
}
