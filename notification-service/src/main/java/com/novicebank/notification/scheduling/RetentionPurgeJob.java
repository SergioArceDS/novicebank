package com.novicebank.notification.scheduling;

import com.novicebank.notification.service.RetentionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class RetentionPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionPurgeJob.class);

    private final RetentionService retention;

    RetentionPurgeJob(RetentionService retention) {
        this.retention = retention;
    }

    @Scheduled(fixedDelayString = "${novicebank.retention.purge-interval}",
            initialDelayString = "${novicebank.retention.purge-interval}")
    void purge() {
        try {
            RetentionService.Purged purged = retention.purge();
            if (purged.any()) {
                log.info("Purged {} finished notices and {} inbox entries", purged.finishedNotices(),
                        purged.inboxMessages());
            }
        } catch (RuntimeException e) {
            log.warn("Retention purge failed and will be retried on the next run", e);
        }
    }
}
