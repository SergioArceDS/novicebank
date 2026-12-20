package com.novicebank.notification.notice;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record TransferFact(
        UUID transferId,
        TransferType type,
        BigDecimal amount,
        String currency,
        String destinationAccountMasked,
        @Nullable String destinationBankCode,
        Instant occurredAt) {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final Pattern MASKED_ACCOUNT = Pattern.compile("\\*{2,16}[0-9]{4}");
    private static final Pattern BANK_CODE = Pattern.compile("[A-Z]{6}[A-Z0-9]{2}");
    private static final int AMOUNT_DECIMALS = 2;

    public TransferFact {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(destinationAccountMasked, "destinationAccountMasked");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > AMOUNT_DECIMALS) {
            throw new IllegalArgumentException("The amount must be positive with at most two decimals");
        }
        if (!CURRENCY.matcher(currency).matches()) {
            throw new IllegalArgumentException("The currency is not an ISO 4217 code");
        }
        if (!MASKED_ACCOUNT.matcher(destinationAccountMasked).matches()) {
            throw new IllegalArgumentException("The destination account number is not masked");
        }
        if ((type == TransferType.INTERBANK) != (destinationBankCode != null)) {
            throw new IllegalArgumentException("Only interbank transfers carry a destination bank code");
        }
        if (destinationBankCode != null && !BANK_CODE.matcher(destinationBankCode).matches()) {
            throw new IllegalArgumentException("The destination bank code is not an 8-character BIC");
        }
    }
}
