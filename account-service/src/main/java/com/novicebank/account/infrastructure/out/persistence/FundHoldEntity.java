package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.hold.FundHoldId;
import com.novicebank.account.domain.hold.FundHoldStatus;
import com.novicebank.account.domain.ledger.LedgerTransactionId;
import com.novicebank.account.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Entity
@Table(name = "fund_hold")
class FundHoldEntity {

    @Id
    private UUID id;

    @Column(name = "transfer_id", nullable = false, updatable = false)
    private UUID transferId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private FundHoldStatus status;

    @Column(name = "reserved_at", nullable = false, updatable = false)
    private Instant reservedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "ledger_transaction_id")
    private UUID ledgerTransactionId;

    protected FundHoldEntity() {
    }

    static FundHoldEntity from(FundHold hold) {
        FundHoldEntity entity = new FundHoldEntity();
        entity.id = hold.id().value();
        entity.transferId = hold.transferId();
        entity.accountId = hold.accountId().value();
        entity.amount = hold.amount().amount();
        entity.currency = hold.amount().currency().getCurrencyCode();
        entity.reservedAt = hold.reservedAt();
        entity.apply(hold);
        return entity;
    }

    void apply(FundHold hold) {
        status = hold.status();
        resolvedAt = hold.resolvedAt();
        ledgerTransactionId = hold.ledgerTransactionId() == null ? null : hold.ledgerTransactionId().value();
    }

    FundHold toDomain() {
        return FundHold.restore(
                new FundHoldId(id),
                transferId,
                new AccountId(accountId),
                new Money(amount, Currency.getInstance(currency)),
                reservedAt,
                status,
                resolvedAt,
                ledgerTransactionId == null ? null : new LedgerTransactionId(ledgerTransactionId));
    }
}
