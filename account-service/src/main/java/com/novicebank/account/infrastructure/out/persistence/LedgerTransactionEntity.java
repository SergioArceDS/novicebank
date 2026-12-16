package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.ledger.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_transaction")
class LedgerTransactionEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private TransactionType type;

    @Column(name = "description", nullable = false, length = 140)
    private String description;

    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    protected LedgerTransactionEntity() {
    }

    static LedgerTransactionEntity from(LedgerTransaction transaction) {
        LedgerTransactionEntity entity = new LedgerTransactionEntity();
        entity.id = transaction.id().value();
        entity.type = transaction.type();
        entity.description = transaction.description();
        entity.transferId = transaction.transferId();
        entity.postedAt = transaction.postedAt();
        return entity;
    }
}
