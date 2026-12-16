package com.novicebank.account.application.port.out;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerTransaction;

import java.time.Instant;

public interface LedgerRepository {

    void add(LedgerTransaction transaction);

    long countEntriesSince(AccountId accountId, EntryType type, Instant since);
}
