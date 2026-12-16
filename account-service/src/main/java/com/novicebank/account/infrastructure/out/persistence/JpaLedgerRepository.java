package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.application.port.out.LedgerRepository;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
class JpaLedgerRepository implements LedgerRepository {

    private final EntityManager entityManager;
    private final LedgerEntryJpaRepository entries;

    JpaLedgerRepository(EntityManager entityManager, LedgerEntryJpaRepository entries) {
        this.entityManager = entityManager;
        this.entries = entries;
    }

    @Override
    public void add(LedgerTransaction transaction) {
        entityManager.persist(LedgerTransactionEntity.from(transaction));
        transaction.entries().forEach(entry -> entityManager.persist(LedgerEntryEntity.from(transaction, entry)));
    }

    @Override
    public long countEntriesSince(AccountId accountId, EntryType type, Instant since) {
        return entries.countSince(accountId.value(), type, since);
    }
}
