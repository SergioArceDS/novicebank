package com.novicebank.transfer.domain.transfer;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

public final class Transfer {

    public static final int MAX_DESCRIPTION_LENGTH = 140;
    public static final int MAX_REJECTION_REASON_LENGTH = 60;

    private static final int AMOUNT_SCALE = 2;

    private final TransferId id;
    private final TransferType type;
    private final CustomerId initiator;
    private final UUID sourceAccountId;
    private final String maskedDestinationAccountNumber;
    private final BigDecimal amount;
    private final Currency currency;
    private final @Nullable String description;
    private final Instant createdAt;
    private TransferStatus status;
    private @Nullable String rejectionReason;
    private @Nullable Instant completedAt;

    private Transfer(TransferId id, TransferType type, CustomerId initiator, UUID sourceAccountId,
                     String maskedDestinationAccountNumber, BigDecimal amount, Currency currency,
                     @Nullable String description, Instant createdAt, TransferStatus status,
                     @Nullable String rejectionReason, @Nullable Instant completedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.initiator = Objects.requireNonNull(initiator, "initiator");
        this.sourceAccountId = Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        this.maskedDestinationAccountNumber = Objects.requireNonNull(maskedDestinationAccountNumber,
                "maskedDestinationAccountNumber");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.description = description;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = Objects.requireNonNull(status, "status");
        this.rejectionReason = rejectionReason;
        this.completedAt = completedAt;
    }

    public static Transfer requestInternal(TransferId id, CustomerId initiator, UUID sourceAccountId,
                                           AccountNumber destination, BigDecimal amount, Currency currency,
                                           @Nullable String description, Instant now) {
        return new Transfer(id, TransferType.INTERNAL, initiator, sourceAccountId, destination.masked(),
                validAmount(amount), currency, validDescription(description), now, TransferStatus.PENDING, null,
                null);
    }

    public static Transfer restore(TransferId id, TransferType type, CustomerId initiator, UUID sourceAccountId,
                                   String maskedDestinationAccountNumber, BigDecimal amount, Currency currency,
                                   @Nullable String description, Instant createdAt, TransferStatus status,
                                   @Nullable String rejectionReason, @Nullable Instant completedAt) {
        return new Transfer(id, type, initiator, sourceAccountId, maskedDestinationAccountNumber, amount, currency,
                description, createdAt, status, rejectionReason, completedAt);
    }

    public boolean complete(Instant at) {
        if (status.isFinal()) {
            return false;
        }
        status = TransferStatus.COMPLETED;
        completedAt = Objects.requireNonNull(at, "at");
        return true;
    }

    public boolean reject(String reason, Instant at) {
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank() || reason.length() > MAX_REJECTION_REASON_LENGTH) {
            throw new IllegalArgumentException("A rejection reason must have between 1 and "
                    + MAX_REJECTION_REASON_LENGTH + " characters");
        }
        if (status.isFinal()) {
            return false;
        }
        status = TransferStatus.REJECTED;
        rejectionReason = reason;
        completedAt = Objects.requireNonNull(at, "at");
        return true;
    }

    private static BigDecimal validAmount(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A transfer amount must be positive");
        }
        if (amount.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw new IllegalArgumentException("A transfer amount cannot have more than two decimals");
        }
        return amount.setScale(AMOUNT_SCALE, RoundingMode.UNNECESSARY);
    }

    private static @Nullable String validDescription(@Nullable String description) {
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("A description cannot exceed " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return description == null || description.isBlank() ? null : description;
    }

    public TransferId id() {
        return id;
    }

    public TransferType type() {
        return type;
    }

    public CustomerId initiator() {
        return initiator;
    }

    public UUID sourceAccountId() {
        return sourceAccountId;
    }

    public String maskedDestinationAccountNumber() {
        return maskedDestinationAccountNumber;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Currency currency() {
        return currency;
    }

    public @Nullable String description() {
        return description;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public TransferStatus status() {
        return status;
    }

    public @Nullable String rejectionReason() {
        return rejectionReason;
    }

    public @Nullable Instant completedAt() {
        return completedAt;
    }
}
