package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.domain.ledger.Counterparty;
import com.novicebank.account.domain.ledger.Direction;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerEntry;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_entry")
class LedgerEntryEntity {

    @Id
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private UUID transactionId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private EntryType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 6)
    private Direction direction;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "sequence")
    private Long sequence;

    @Column(name = "balance_after", precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Column(name = "counterparty_account_number", length = 20)
    private String counterpartyAccountNumber;

    @Column(name = "counterparty_bank_code", length = 8)
    private String counterpartyBankCode;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    protected LedgerEntryEntity() {
    }

    static LedgerEntryEntity from(LedgerTransaction transaction, LedgerEntry entry) {
        LedgerEntryEntity entity = new LedgerEntryEntity();
        entity.id = entry.id().value();
        entity.transactionId = transaction.id().value();
        entity.accountId = entry.accountId().value();
        entity.type = entry.type();
        entity.direction = entry.direction();
        entity.amount = entry.amount().amount();
        entity.currency = entry.amount().currency().getCurrencyCode();
        entity.sequence = entry.sequence();
        entity.balanceAfter = entry.balanceAfter() == null ? null : entry.balanceAfter().amount();
        switch (entry.counterparty()) {
            case Counterparty.Internal internal -> entity.counterpartyAccountNumber = internal.accountNumber().value();
            case Counterparty.External external -> {
                entity.counterpartyAccountNumber = external.maskedAccountNumber();
                entity.counterpartyBankCode = external.bankCode();
            }
            case null -> {
            }
        }
        entity.postedAt = transaction.postedAt();
        return entity;
    }
}
