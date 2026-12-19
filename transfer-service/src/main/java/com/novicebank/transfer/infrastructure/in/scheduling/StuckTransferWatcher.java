package com.novicebank.transfer.infrastructure.in.scheduling;

import com.novicebank.transfer.application.port.in.DetectStuckTransfersQuery;
import com.novicebank.transfer.application.port.in.StuckTransfers;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import com.novicebank.transfer.infrastructure.config.TransfersProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Component
class StuckTransferWatcher {

    static final String METRIC = "transfers.stuck";
    static final String STATUS_TAG = "status";

    private static final Logger log = LoggerFactory.getLogger(StuckTransferWatcher.class);

    private final DetectStuckTransfersQuery stuckTransfers;
    private final TransfersProperties properties;
    private final Map<TransferStatus, AtomicLong> stuck = new EnumMap<>(TransferStatus.class);

    StuckTransferWatcher(DetectStuckTransfersQuery stuckTransfers, TransfersProperties properties,
                         MeterRegistry meterRegistry) {
        this.stuckTransfers = stuckTransfers;
        this.properties = properties;
        Arrays.stream(TransferStatus.values()).filter(TransferStatus::advancesOnItsOwn).forEach(status -> {
            AtomicLong count = new AtomicLong();
            stuck.put(status, count);
            Gauge.builder(METRIC, count, AtomicLong::get)
                    .description("Transfers that have stayed in an intermediate status for longer than expected")
                    .tag(STATUS_TAG, status.name())
                    .register(meterRegistry);
        });
    }

    @Scheduled(fixedDelayString = "${novicebank.transfers.stuck-check-interval}")
    void check() {
        StuckTransfers found = stuckTransfers.inProgressLongerThan(properties.stuckAfter());
        found.groups().forEach(group -> {
            stuck.get(group.status()).set(group.count());
            if (group.count() > 0) {
                log.warn("ALERT: {} transfers have been {} for more than {}; the oldest are {}", group.count(),
                        group.status(), properties.stuckAfter(), group.oldest());
            }
        });
    }
}
