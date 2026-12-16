package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.domain.ledger.EntryType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.util.UUID;

interface LedgerEntryJpaRepository extends Repository<LedgerEntryEntity, UUID> {

    @Query("""
            select count(e) from LedgerEntryEntity e
            where e.accountId = :accountId and e.type = :type and e.postedAt >= :since
            """)
    long countSince(UUID accountId, EntryType type, Instant since);
}
