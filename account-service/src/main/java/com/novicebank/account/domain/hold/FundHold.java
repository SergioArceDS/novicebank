package com.novicebank.account.domain.hold;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.ledger.LedgerTransactionId;
import com.novicebank.account.domain.money.Money;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public final class FundHold {

    private final FundHoldId id;
    private final UUID transferId;
    private final AccountId accountId;
    private final Money amount;
    private final Instant reservedAt;
    private FundHoldStatus status;
    private @Nullable Instant resolvedAt;
    private @Nullable LedgerTransactionId ledgerTransactionId;

    private FundHold(FundHoldId id, UUID transferId, AccountId accountId, Money amount, Instant reservedAt,
                     FundHoldStatus status, @Nullable Instant resolvedAt,
                     @Nullable LedgerTransactionId ledgerTransactionId) {
        this.id = Objects.requireNonNull(id, "id");
        this.transferId = Objects.requireNonNull(transferId, "transferId");
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.reservedAt = Objects.requireNonNull(reservedAt, "reservedAt");
        this.status = Objects.requireNonNull(status, "status");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("A hold must be positive");
        }
        if ((status == FundHoldStatus.ACTIVE) != (resolvedAt == null)) {
            throw new IllegalArgumentException("Only a resolved hold has a resolution time");
        }
        if ((status == FundHoldStatus.CAPTURED) != (ledgerTransactionId != null)) {
            throw new IllegalArgumentException("Only a captured hold has a ledger transaction");
        }
        this.resolvedAt = resolvedAt;
        this.ledgerTransactionId = ledgerTransactionId;
    }

    public static FundHold place(UUID transferId, AccountId accountId, Money amount, Instant reservedAt) {
        return new FundHold(FundHoldId.newId(), transferId, accountId, amount, reservedAt, FundHoldStatus.ACTIVE,
                null, null);
    }

    public static FundHold restore(FundHoldId id, UUID transferId, AccountId accountId, Money amount,
                                   Instant reservedAt, FundHoldStatus status, @Nullable Instant resolvedAt,
                                   @Nullable LedgerTransactionId ledgerTransactionId) {
        return new FundHold(id, transferId, accountId, amount, reservedAt, status, resolvedAt, ledgerTransactionId);
    }

    public void capture(LedgerTransactionId transactionId, Instant capturedAt) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(capturedAt, "capturedAt");
        requireActive();
        status = FundHoldStatus.CAPTURED;
        resolvedAt = capturedAt;
        ledgerTransactionId = transactionId;
    }

    public void release(Instant releasedAt) {
        Objects.requireNonNull(releasedAt, "releasedAt");
        requireActive();
        status = FundHoldStatus.RELEASED;
        resolvedAt = releasedAt;
    }

    public boolean isActive() {
        return status == FundHoldStatus.ACTIVE;
    }

    public FundHoldId id() {
        return id;
    }

    public UUID transferId() {
        return transferId;
    }

    public AccountId accountId() {
        return accountId;
    }

    public Money amount() {
        return amount;
    }

    public Instant reservedAt() {
        return reservedAt;
    }

    public FundHoldStatus status() {
        return status;
    }

    public @Nullable Instant resolvedAt() {
        return resolvedAt;
    }

    public @Nullable LedgerTransactionId ledgerTransactionId() {
        return ledgerTransactionId;
    }

    private void requireActive() {
        if (status != FundHoldStatus.ACTIVE) {
            throw new IllegalStateException("Hold " + id.value() + " is already " + status);
        }
    }
}
