package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.PurgeExpiredIdempotencyRecordsUseCase;
import com.novicebank.transfer.application.port.out.IdempotencyStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

@Service
class IdempotencyRetentionService implements PurgeExpiredIdempotencyRecordsUseCase {

    private final IdempotencyStore store;
    private final Clock clock;

    IdempotencyRetentionService(IdempotencyStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int purgeOlderThan(Duration retention) {
        return store.deleteCreatedBefore(clock.instant().minus(retention));
    }
}
