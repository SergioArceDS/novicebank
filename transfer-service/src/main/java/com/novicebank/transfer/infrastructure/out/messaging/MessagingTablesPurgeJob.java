package com.novicebank.transfer.infrastructure.out.messaging;

import com.novicebank.transfer.infrastructure.config.MessagingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Component
class MessagingTablesPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(MessagingTablesPurgeJob.class);

    private final JdbcClient jdbc;
    private final MessagingProperties properties;
    private final Clock clock;

    MessagingTablesPurgeJob(JdbcClient jdbc, MessagingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${novicebank.messaging.purge-interval}",
            initialDelayString = "${novicebank.messaging.purge-interval}")
    void purge() {
        int outbox = jdbc.sql("DELETE FROM outbox_message WHERE published_at < :threshold")
                .param("threshold", olderThan(properties.outboxRetention()))
                .update();
        int inbox = jdbc.sql("DELETE FROM inbox_message WHERE received_at < :threshold")
                .param("threshold", olderThan(properties.inboxRetention()))
                .update();
        if (outbox + inbox > 0) {
            log.info("Purged {} published outbox messages and {} inbox entries", outbox, inbox);
        }
    }

    private OffsetDateTime olderThan(Duration retention) {
        return OffsetDateTime.ofInstant(clock.instant().minus(retention), ZoneOffset.UTC);
    }
}
