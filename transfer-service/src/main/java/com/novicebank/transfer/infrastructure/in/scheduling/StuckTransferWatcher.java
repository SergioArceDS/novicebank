package com.novicebank.transfer.infrastructure.in.scheduling;

import com.novicebank.transfer.application.port.in.DetectStuckTransfersQuery;
import com.novicebank.transfer.application.port.in.StuckTransfers;
import com.novicebank.transfer.infrastructure.config.TransfersProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

@Component
class StuckTransferWatcher {

    static final String METRIC = "transfers.stuck";

    private static final Logger log = LoggerFactory.getLogger(StuckTransferWatcher.class);

    private final DetectStuckTransfersQuery stuckTransfers;
    private final TransfersProperties properties;
    private final AtomicLong stuck = new AtomicLong();

    StuckTransferWatcher(DetectStuckTransfersQuery stuckTransfers, TransfersProperties properties,
                         MeterRegistry meterRegistry) {
        this.stuckTransfers = stuckTransfers;
        this.properties = properties;
        Gauge.builder(METRIC, stuck, AtomicLong::get)
                .description("Transfers that have been PENDING for longer than expected")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${novicebank.transfers.stuck-check-interval}")
    void check() {
        StuckTransfers found = stuckTransfers.pendingLongerThan(properties.stuckAfter());
        stuck.set(found.count());
        if (found.count() > 0) {
            log.warn("{} transfers have been PENDING for more than {}; the oldest are {}", found.count(),
                    properties.stuckAfter(), found.oldest());
        }
    }
}
