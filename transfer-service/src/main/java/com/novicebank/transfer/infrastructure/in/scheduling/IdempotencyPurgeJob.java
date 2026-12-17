package com.novicebank.transfer.infrastructure.in.scheduling;

import com.novicebank.transfer.application.port.in.PurgeExpiredIdempotencyRecordsUseCase;
import com.novicebank.transfer.infrastructure.config.IdempotencyProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class IdempotencyPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyPurgeJob.class);

    private final PurgeExpiredIdempotencyRecordsUseCase purge;
    private final IdempotencyProperties properties;

    IdempotencyPurgeJob(PurgeExpiredIdempotencyRecordsUseCase purge, IdempotencyProperties properties) {
        this.purge = purge;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${novicebank.idempotency.purge-interval}",
            initialDelayString = "${novicebank.idempotency.purge-interval}")
    void purgeExpiredRecords() {
        int purged = purge.purgeOlderThan(properties.retention());
        if (purged > 0) {
            log.info("Purged {} expired idempotency records", purged);
        }
    }
}
